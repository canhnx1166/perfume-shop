"use client";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import Icon from "@/components/Icon";
import { login, logout } from "@/lib/auth";
import { useAuth } from "@/lib/useAuth";

/** Đăng nhập riêng cho khu quản trị (không dùng giao diện đăng nhập của cửa hàng). Chỉ nhận ADMIN/STAFF. */
export default function AdminLoginPage() {
  const router = useRouter();
  const user = useAuth();
  const [err, setErr] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const nextUrl = () => {
    const n = new URLSearchParams(location.search).get("next");
    return n && n.startsWith("/admin") && !n.startsWith("/admin/dang-nhap") ? n : "/admin";
  };

  // Đã đăng nhập bằng tài khoản quản trị -> vào thẳng trang quản trị
  useEffect(() => {
    if (user && (user.role === "ADMIN" || user.role === "STAFF")) router.replace(nextUrl());
  }, [user, router]);

  async function submit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    setBusy(true); setErr(null);
    try {
      const u = await login(String(f.get("email")), String(f.get("password")));
      if (u.role !== "ADMIN" && u.role !== "STAFF") {
        await logout();
        setErr("Tài khoản này là tài khoản khách hàng, không có quyền vào trang quản trị.");
        return;
      }
      router.replace(nextUrl());
    } catch (e) { setErr((e as Error).message); } finally { setBusy(false); }
  }

  return (
    <div className="admin-login">
      <form className="admin-login-card" onSubmit={submit}>
        <div className="admin-login-brand">
          <Icon name="sparkle" />
          <span><b>Hương Lưu</b><small>Quản trị</small></span>
        </div>
        <h1>Đăng nhập quản trị</h1>
        <p className="admin-login-sub">Dành cho tài khoản quản trị viên và nhân viên.</p>
        <label>Email<input name="email" type="email" required autoComplete="username" autoFocus /></label>
        <label>Mật khẩu<input name="password" type="password" required autoComplete="current-password" /></label>
        {err && <p className="admin-login-error" role="alert">{err}</p>}
        <button className="primary" disabled={busy}>{busy ? "Đang đăng nhập…" : "Đăng nhập"}</button>
        <Link className="admin-login-back" href="/"><Icon name="external" />Về cửa hàng</Link>
      </form>
    </div>
  );
}
