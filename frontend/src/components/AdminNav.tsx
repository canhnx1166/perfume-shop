"use client";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { useEffect, useState } from "react";
import Icon, { type IconName } from "@/components/Icon";
import { api } from "@/lib/auth";

type Item = { href: string; label: string; icon: IconName; exact?: boolean };
export const ADMIN_NAV: { label: string; items: Item[] }[] = [
  { label: "", items: [{ href: "/admin", label: "Tổng quan", icon: "dashboard", exact: true }] },
  { label: "Danh mục hàng", items: [
    { href: "/admin/san-pham", label: "Sản phẩm", icon: "box" },
    { href: "/admin/thuong-hieu", label: "Thương hiệu", icon: "tag" },
    { href: "/admin/danh-muc", label: "Danh mục", icon: "folder" },
    { href: "/admin/kho", label: "Kho", icon: "warehouse" },
  ] },
  { label: "Bán hàng", items: [
    { href: "/admin/don-hang", label: "Đơn hàng", icon: "receipt" },
    { href: "/admin/khuyen-mai", label: "Khuyến mãi", icon: "percent" },
    { href: "/admin/banner", label: "Banner", icon: "image" },
    { href: "/admin/danh-gia", label: "Đánh giá", icon: "star" },
  ] },
];

export const isActive = (path: string, it: Item) => (it.exact ? path === it.href : path === it.href || path.startsWith(it.href + "/"));

/** Chỉ hiện khi backend chạy profile chaos (môi trường dev). */
const CHAOS_ITEM: Item = { href: "/admin/gia-lap-su-co", label: "Giả lập sự cố", icon: "bolt" };

export default function AdminNav() {
  const path = usePathname();
  const [chaos, setChaos] = useState(false);
  useEffect(() => { api("/admin/chaos/status").then(() => setChaos(true)).catch(() => setChaos(false)); }, []);
  return (
    <nav className="admin-nav" aria-label="Menu quản trị">
      {ADMIN_NAV.map((g) => (
        <div key={g.label || "top"} style={{ display: "contents" }}>
          {g.label && <span className="nav-label">{g.label}</span>}
          {g.items.map((it) => (
            <Link key={it.href} href={it.href} className={isActive(path, it) ? "active" : undefined} aria-current={isActive(path, it) ? "page" : undefined}>
              <Icon name={it.icon} />{it.label}
            </Link>
          ))}
        </div>
      ))}
      {chaos && (
        <>
          <span className="nav-label">Hệ thống (dev)</span>
          <Link href={CHAOS_ITEM.href} className={isActive(path, CHAOS_ITEM) ? "active" : undefined} aria-current={isActive(path, CHAOS_ITEM) ? "page" : undefined}>
            <Icon name={CHAOS_ITEM.icon} />{CHAOS_ITEM.label}
          </Link>
        </>
      )}
      <Link href="/admin/san-pham/moi" className="admin-nav-cta"><Icon name="plus" />Thêm sản phẩm</Link>
    </nav>
  );
}
