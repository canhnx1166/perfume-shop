"use client";
import Link from "next/link";
import { useAuth } from "@/lib/useAuth";
import type { Role } from "@/lib/auth";

/** Chặn ở giao diện cho trang cần đăng nhập. Bảo vệ thật nằm ở API (JWT + role). */
export default function RequireAuth({ roles, children }: { roles?: Role[]; children: React.ReactNode }) {
  const user = useAuth();
  if (user === undefined) return <p className="muted">Đang tải…</p>;
  if (!user) {
    return (
      <div className="panel center">
        <p>Bạn cần đăng nhập để xem trang này.</p>
        <Link className="button primary" href={`/dang-nhap?next=${encodeURIComponent(typeof location !== "undefined" ? location.pathname : "/")}`}>Đăng nhập</Link>
      </div>
    );
  }
  if (roles && !roles.includes(user.role)) return <div className="panel center"><p>Tài khoản không có quyền truy cập trang này.</p></div>;
  return <>{children}</>;
}
