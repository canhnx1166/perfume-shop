"use client";

// Lưu token ở localStorage (đơn giản cho MVP). Rủi ro: XSS đọc được token.
// Khi lên production nên chuyển refresh token sang cookie HttpOnly qua route handler của Next.
const KEY = "perfume_auth";

export type Role = "ADMIN" | "STAFF" | "CUSTOMER";
export interface AuthUser { id: number; email: string; fullName: string; phone?: string; role: Role }
interface Stored { accessToken: string; refreshToken: string; user: AuthUser }

export function getAuth(): Stored | null {
  if (typeof window === "undefined") return null;
  try { return JSON.parse(localStorage.getItem(KEY) ?? "null"); } catch { return null; }
}

export function setAuth(s: Stored | null) {
  if (s) localStorage.setItem(KEY, JSON.stringify(s)); else localStorage.removeItem(KEY);
  window.dispatchEvent(new Event("auth-changed"));
}

export class ApiError extends Error {
  constructor(public status: number, message: string, public body?: Record<string, unknown>) { super(message); }
}

let refreshing: Promise<boolean> | null = null;

async function refresh(): Promise<boolean> {
  const a = getAuth();
  if (!a) return false;
  refreshing ??= fetch("/api/v1/auth/refresh", {
    method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ refreshToken: a.refreshToken }),
  }).then(async (r) => {
    if (!r.ok) { setAuth(null); return false; }
    const b = await r.json();
    setAuth({ accessToken: b.accessToken, refreshToken: b.refreshToken, user: b.user });
    return true;
  }).finally(() => { refreshing = null; });
  return refreshing;
}

/** fetch tới /api/v1 kèm Bearer token, tự refresh 1 lần khi 401. Ném ApiError với thông điệp tiếng Việt từ ProblemDetail. */
export async function api<T = unknown>(path: string, init: RequestInit & { json?: unknown } = {}): Promise<T> {
  const doFetch = () => {
    const headers = new Headers(init.headers);
    const a = getAuth();
    if (a) headers.set("Authorization", `Bearer ${a.accessToken}`);
    if (init.json !== undefined) headers.set("Content-Type", "application/json");
    return fetch(`/api/v1${path}`, { ...init, headers, body: init.json !== undefined ? JSON.stringify(init.json) : init.body });
  };
  let res = await doFetch();
  if (res.status === 401 && getAuth() && (await refresh())) res = await doFetch();
  if (res.status === 204) return undefined as T;
  const text = await res.text();
  const body = text ? JSON.parse(text) : undefined;
  if (!res.ok) {
    const fields = body?.errors ? Object.values(body.errors as Record<string, string>).join("; ") : "";
    throw new ApiError(res.status, (body?.detail ?? `Lỗi ${res.status}`) + (fields ? `: ${fields}` : ""), body);
  }
  return body as T;
}

/** Tải file từ API cần đăng nhập (Excel/PDF): fetch kèm token rồi lưu bằng thẻ <a download>. */
export async function download(path: string, filename: string): Promise<void> {
  const doFetch = () => {
    const a = getAuth();
    return fetch(`/api/v1${path}`, { headers: a ? { Authorization: `Bearer ${a.accessToken}` } : {} });
  };
  let res = await doFetch();
  if (res.status === 401 && getAuth() && (await refresh())) res = await doFetch();
  if (!res.ok) {
    const body = await res.json().catch(() => undefined);
    throw new ApiError(res.status, body?.detail ?? `Lỗi ${res.status}`, body);
  }
  const url = URL.createObjectURL(await res.blob());
  const link = document.createElement("a");
  link.href = url;
  link.download = filename;
  document.body.appendChild(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 10_000);
}

export async function login(email: string, password: string) {
  const b = await api<Stored & { user: AuthUser }>("/auth/login", { method: "POST", json: { email, password } });
  setAuth({ accessToken: b.accessToken, refreshToken: b.refreshToken, user: b.user });
  return b.user;
}

export async function register(data: { email: string; password: string; fullName: string; phone?: string; marketingConsent?: boolean }) {
  const b = await api<Stored & { user: AuthUser }>("/auth/register", { method: "POST", json: data });
  setAuth({ accessToken: b.accessToken, refreshToken: b.refreshToken, user: b.user });
  return b.user;
}

export async function logout() {
  const a = getAuth();
  if (a) await fetch("/api/v1/auth/logout", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ refreshToken: a.refreshToken }) }).catch(() => {});
  setAuth(null);
}
