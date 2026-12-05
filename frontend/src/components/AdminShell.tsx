"use client";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import AdminNav, { ADMIN_NAV, isActive } from "@/components/AdminNav";
import Icon from "@/components/Icon";
import { logout } from "@/lib/auth";
import { useAuth } from "@/lib/useAuth";

function pageTitle(path: string) {
  if (path === "/admin/san-pham/moi") return ["Sản phẩm", "Thêm mới"];
  if (/^\/admin\/san-pham\/\d+/.test(path)) return ["Sản phẩm", "Chỉnh sửa"];
  for (const g of ADMIN_NAV) for (const it of g.items) if (isActive(path, it)) return [it.label];
  return ["Quản trị"];
}

export default function AdminShell({ children }: { children: React.ReactNode }) {
  const user = useAuth();
  const router = useRouter();
  const path = usePathname();
  const [open, setOpen] = useState(false);
  useEffect(() => setOpen(false), [path]);
  useEffect(() => {
    if (user === null) router.replace(`/admin/dang-nhap?next=${encodeURIComponent(path)}`);
  }, [user, path, router]);

  if (user === undefined || user === null) {
    return <div className="admin-gate"><p className="muted">{user === null ? "Đang chuyển tới trang đăng nhập…" : "Đang tải…"}</p></div>;
  }
  if (user.role !== "ADMIN" && user.role !== "STAFF") {
    return (
      <div className="admin-gate">
        <div className="panel">
          <h1>Không có quyền truy cập</h1>
          <p>Tài khoản <b>{user.email}</b> là tài khoản khách hàng. Trang quản trị chỉ dành cho tài khoản ADMIN hoặc STAFF.</p>
          <div className="row gap" style={{ justifyContent: "center", marginTop: 16 }}>
            <button className="primary" onClick={async () => { await logout(); router.replace(`/admin/dang-nhap?next=${encodeURIComponent(path)}`); }}>Đăng nhập tài khoản khác</button>
            <Link className="button outline" href="/">Về cửa hàng</Link>
          </div>
        </div>
      </div>
    );
  }

  const [title, sub] = pageTitle(path);
  return (
    <div className={`admin-shell${open ? " nav-open" : ""}`}>
      <aside className="admin-sidebar" aria-label="Thanh điều hướng quản trị">
        <Link href="/admin" className="admin-brand"><Icon name="sparkle" /><span><b>Hương Lưu</b><small>Quản trị</small></span></Link>
        <AdminNav />
        <div className="admin-sidebar-foot">
          <Link href="/" target="_blank"><Icon name="external" />Xem cửa hàng</Link>
          <a href={`${process.env.NEXT_PUBLIC_API_PUBLIC_URL ?? "http://localhost:8080"}/swagger-ui.html`} target="_blank" rel="noreferrer"><Icon name="code" />Swagger API</a>
        </div>
      </aside>
      <div className="admin-body">
        <header className="admin-topbar">
          <button type="button" className="admin-menu-btn" aria-label="Mở menu" aria-expanded={open} onClick={() => setOpen(!open)}><Icon name="menu" /></button>
          <div className="crumb">{title}{sub && <span> / {sub}</span>}</div>
          <Link className="button outline btn-sm hide-sm" href="/" target="_blank"><Icon name="external" />Xem cửa hàng</Link>
          <div className="admin-user"><b>{user.fullName}</b><small>{user.role === "ADMIN" ? "Quản trị viên" : "Nhân viên"} · {user.email}</small></div>
          <button type="button" className="btn-sm" onClick={async () => { await logout(); router.replace("/admin/dang-nhap"); }} title="Đăng xuất">
            <Icon name="logout" /><span className="hide-sm">Đăng xuất</span>
          </button>
        </header>
        <main className="admin-main">{children}</main>
      </div>
      {open && <div className="admin-scrim" onClick={() => setOpen(false)} />}
    </div>
  );
}
