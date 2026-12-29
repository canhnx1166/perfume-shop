import { api, setAuth, type AuthUser } from "./auth";

/**
 * Passkey (WebAuthn): trình duyệt nhờ thiết bị quét vân tay/khuôn mặt/PIN rồi ký challenge của server.
 * Dữ liệu sinh trắc học không rời thiết bị, server chỉ nhận chữ ký.
 */
export interface Passkey { id: string; label: string; createdAt: string; lastUsedAt?: string }

type Json = Record<string, unknown>;
interface Descriptor { id: string; type: "public-key"; transports?: AuthenticatorTransport[] }
type CreationOptions = Omit<PublicKeyCredentialCreationOptions, "challenge" | "user" | "excludeCredentials">
  & { challenge: string; user: { id: string; name: string; displayName: string }; excludeCredentials?: Descriptor[] };
type RequestOptions = Omit<PublicKeyCredentialRequestOptions, "challenge" | "allowCredentials"> & { challenge: string };

export function passkeySupported() {
  return typeof window !== "undefined" && window.isSecureContext && "PublicKeyCredential" in window;
}

// Tự đổi base64url thay vì dùng PublicKeyCredential.parse…FromJSON()/toJSON(): các hàm đó chưa có trên iOS cũ hơn 18.4.
function decode(s: string): ArrayBuffer {
  const bin = atob(s.replace(/-/g, "+").replace(/_/g, "/"));
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out.buffer;
}
function encode(b: ArrayBuffer): string {
  let bin = "";
  for (const x of new Uint8Array(b)) bin += String.fromCharCode(x);
  return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function toJson(c: PublicKeyCredential, response: Json): Json {
  return { id: c.id, rawId: encode(c.rawId), type: c.type, response,
    authenticatorAttachment: c.authenticatorAttachment ?? undefined, clientExtensionResults: {} };
}

/** Lỗi của trình duyệt là tiếng Anh và khó hiểu. Trả null khi người dùng tự bấm hủy (không cần báo lỗi). */
export function passkeyError(e: unknown): string | null {
  if (!(e instanceof DOMException)) return (e as Error).message;
  switch (e.name) {
    case "AbortError": return null;
    case "NotAllowedError": return "Chưa xác nhận được: bạn đã hủy, hết thời gian chờ, hoặc thiết bị này chưa có Passkey của shop.";
    case "InvalidStateError": return "Thiết bị này đã có Passkey cho tài khoản của bạn rồi.";
    case "SecurityError": return "Địa chỉ web này không khớp với tên miền đã cấu hình cho Passkey.";
    default: return "Thiết bị không tạo hoặc đọc được Passkey. Hãy kiểm tra đã bật khóa màn hình chưa.";
  }
}

export async function addPasskey(password: string, label: string): Promise<Passkey[]> {
  const o = await api<CreationOptions>("/me/passkeys/options", { method: "POST", json: { password } });
  const c = await navigator.credentials.create({ publicKey: {
    ...o, challenge: decode(o.challenge), user: { ...o.user, id: decode(o.user.id) },
    excludeCredentials: o.excludeCredentials?.map((d) => ({ ...d, id: decode(d.id) })),
  } }) as PublicKeyCredential;
  const r = c.response as AuthenticatorAttestationResponse;
  return api<Passkey[]>("/me/passkeys", { method: "POST", json: { challenge: o.challenge, label, credential: toJson(c, {
    attestationObject: encode(r.attestationObject), clientDataJSON: encode(r.clientDataJSON), transports: r.getTransports?.() ?? [],
  }) } });
}

export async function loginWithPasskey(): Promise<AuthUser> {
  const o = await api<RequestOptions>("/auth/passkey/options", { method: "POST" });
  const c = await navigator.credentials.get({ publicKey: { ...o, challenge: decode(o.challenge), allowCredentials: [] } }) as PublicKeyCredential;
  const r = c.response as AuthenticatorAssertionResponse;
  const b = await api<{ accessToken: string; refreshToken: string; user: AuthUser }>("/auth/passkey/login", { method: "POST", json: {
    challenge: o.challenge, credential: toJson(c, {
      authenticatorData: encode(r.authenticatorData), clientDataJSON: encode(r.clientDataJSON), signature: encode(r.signature),
      userHandle: r.userHandle ? encode(r.userHandle) : undefined,
    }) } });
  setAuth({ accessToken: b.accessToken, refreshToken: b.refreshToken, user: b.user });
  return b.user;
}

/** Tên gợi ý, ví dụ "Windows". Người dùng sửa được. */
export function deviceName() {
  const ua = navigator.userAgent;
  return /iPhone/.test(ua) ? "iPhone" : /iPad/.test(ua) ? "iPad" : /Android/.test(ua) ? "Điện thoại Android"
    : /Windows/.test(ua) ? "Máy Windows" : /Mac OS/.test(ua) ? "Máy Mac" : "Thiết bị của tôi";
}
