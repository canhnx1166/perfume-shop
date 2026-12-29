import Link from "@/components/Link";
import { useRouter } from "@/lib/router";
import { useState } from "react";
import { login, type AuthUser } from "@/lib/auth";
import { loginWithPasskey, passkeyError, passkeySupported } from "@/lib/passkey";

export default function LoginPage() {
  const router = useRouter();
  const [err, setErr] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  async function run(signIn: () => Promise<AuthUser>) {
    setBusy(true); setErr(null);
    try {
      const u = await signIn();
      const next = new URLSearchParams(location.search).get("next");
      router.push(next && next.startsWith("/") && !next.startsWith("//") ? next : u.role === "CUSTOMER" ? "/" : "/admin");
    } catch (e) { setErr(passkeyError(e)); } finally { setBusy(false); }
  }
  function submit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    void run(() => login(String(f.get("email")), String(f.get("password"))));
  }
  return (
    <div className="auth-page">
      <form className="panel auth-card" onSubmit={submit}>
        <h1>Đăng nhập</h1>
        <label>Email<input name="email" type="email" required autoComplete="email" /></label>
        <label>Mật khẩu<input name="password" type="password" required autoComplete="current-password" /></label>
        {err && <p className="error">{err}</p>}
        <button className="primary block" disabled={busy}>{busy ? "Đang đăng nhập…" : "Đăng nhập"}</button>
        {passkeySupported() && <button type="button" className="outline block" disabled={busy} onClick={() => void run(loginWithPasskey)}>Dùng vân tay/khuôn mặt</button>}
        <p className="small center">Chưa có tài khoản? <Link href="/dang-ky">Đăng ký</Link></p>
      </form>
    </div>
  );
}
