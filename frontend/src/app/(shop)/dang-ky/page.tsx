"use client";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { register } from "@/lib/auth";

export default function RegisterPage() {
  const router = useRouter();
  const [err, setErr] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  async function submit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    if (f.get("password") !== f.get("password2")) { setErr("Mật khẩu nhập lại không khớp"); return; }
    setBusy(true); setErr(null);
    try {
      await register({
        email: String(f.get("email")), password: String(f.get("password")), fullName: String(f.get("fullName")),
        phone: String(f.get("phone") || "") || undefined, marketingConsent: f.get("consent") === "on",
      });
      router.push("/");
    } catch (e) { setErr((e as Error).message); } finally { setBusy(false); }
  }
  return (
    <div className="auth-page">
      <form className="panel auth-card" onSubmit={submit}>
        <h1>Đăng ký</h1>
        <label>Họ tên<input name="fullName" required maxLength={120} autoComplete="name" /></label>
        <label>Email<input name="email" type="email" required autoComplete="email" /></label>
        <label>Số điện thoại<input name="phone" pattern="^(0|\+84)[0-9]{9}$" autoComplete="tel" title="VD: 0912345678" /></label>
        <label>Mật khẩu (tối thiểu 8 ký tự)<input name="password" type="password" required minLength={8} autoComplete="new-password" /></label>
        <label>Nhập lại mật khẩu<input name="password2" type="password" required minLength={8} autoComplete="new-password" /></label>
        <label className="check"><input type="checkbox" name="consent" /> Đồng ý nhận email ưu đãi (có thể hủy bất kỳ lúc nào)</label>
        {err && <p className="error">{err}</p>}
        <button className="primary block" disabled={busy}>{busy ? "Đang tạo tài khoản…" : "Đăng ký"}</button>
        <p className="small center">Đã có tài khoản? <Link href="/dang-nhap">Đăng nhập</Link></p>
      </form>
    </div>
  );
}
