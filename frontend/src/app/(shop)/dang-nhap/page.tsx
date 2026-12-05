"use client";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { login } from "@/lib/auth";

export default function LoginPage() {
  const router = useRouter();
  const [err, setErr] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  async function submit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    setBusy(true); setErr(null);
    try {
      const u = await login(String(f.get("email")), String(f.get("password")));
      const next = new URLSearchParams(location.search).get("next");
      router.push(next && next.startsWith("/") && !next.startsWith("//") ? next : u.role === "CUSTOMER" ? "/" : "/admin");
    } catch (e) { setErr((e as Error).message); } finally { setBusy(false); }
  }
  return (
    <div className="auth-page">
      <form className="panel auth-card" onSubmit={submit}>
        <h1>Đăng nhập</h1>
        <label>Email<input name="email" type="email" required autoComplete="email" /></label>
        <label>Mật khẩu<input name="password" type="password" required autoComplete="current-password" /></label>
        {err && <p className="error">{err}</p>}
        <button className="primary block" disabled={busy}>{busy ? "Đang đăng nhập…" : "Đăng nhập"}</button>
        <p className="small center">Chưa có tài khoản? <Link href="/dang-ky">Đăng ký</Link></p>
      </form>
    </div>
  );
}
