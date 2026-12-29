import Link from "@/components/Link";
import { usePathname, useRouter } from "@/lib/router";
import { useEffect, useRef, useState } from "react";
import AdminNav, { ADMIN_NAV, isActive } from "@/components/AdminNav";
import Icon from "@/components/Icon";
import { api, logout } from "@/lib/auth";
import { useAuth } from "@/lib/useAuth";

function pageTitle(path: string) {
  if (path === "/admin/san-pham/moi") return ["Sản phẩm", "Thêm mới"];
  if (/^\/admin\/san-pham\/\d+/.test(path)) return ["Sản phẩm", "Chỉnh sửa"];
  for (const g of ADMIN_NAV) for (const it of g.items) if (isActive(path, it)) return [it.label];
  return ["Quản trị"];
}

interface Alerts { pendingOrders: number; lowStockVariants: number }

function initials(name: string) {
  const w = name.trim().split(/\s+/);
  return ((w.length > 1 ? w[w.length - 2][0] : "") + (w[w.length - 1]?.[0] ?? "")).toUpperCase() || "A";
}

/** Ô tìm nhanh: Enter = tìm đơn nếu gõ số/mã đơn, còn lại tìm sản phẩm; menu gợi ý cho chọn rõ ràng. */
function QuickSearch() {
  const router = useRouter();
  const [q, setQ] = useState("");
  const [open, setOpen] = useState(false);
  const go = (where: "don-hang" | "san-pham") => { setOpen(false); router.push(`/admin/${where}?q=${encodeURIComponent(q.trim())}`); };
  return (
    <form className="admin-search" role="search" onSubmit={(e) => { e.preventDefault(); if (q.trim()) go(/^[#\d+]|^[A-Z]{2,}\d/.test(q.trim()) ? "don-hang" : "san-pham"); }}
      onBlur={(e) => { if (!e.currentTarget.contains(e.relatedTarget as Node)) setOpen(false); }}>
      <input type="search" value={q} onChange={(e) => { setQ(e.target.value); setOpen(!!e.target.value.trim()); }} onFocus={() => setOpen(!!q.trim())}
        placeholder="Tìm sản phẩm, mã đơn, SĐT…" aria-label="Tìm sản phẩm hoặc đơn hàng" />
      <button type="submit" aria-label="Tìm"><Icon name="search" /></button>
      {open && (
        <div className="admin-search-menu">
          <button type="button" onClick={() => go("san-pham")}><Icon name="box" />Tìm sản phẩm “{q.trim()}”</button>
          <button type="button" onClick={() => go("don-hang")}><Icon name="receipt" />Tìm đơn hàng “{q.trim()}”</button>
        </div>
      )}
    </form>
  );
}

/** Chuông thông báo: đơn chờ xử lý + biến thể sắp hết (từ /admin/dashboard/summary, làm mới mỗi 2 phút). */
function Notifications() {
  const [a, setA] = useState<Alerts | null>(null);
  const [open, setOpen] = useState(false);
  const path = usePathname();
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const load = () => api<Alerts>("/admin/dashboard/summary").then(setA).catch(() => {});
    load();
    const t = setInterval(load, 120_000);
    return () => clearInterval(t);
  }, []);
  useEffect(() => setOpen(false), [path]);
  useEffect(() => {
    if (!open) return;
    const close = (e: MouseEvent) => { if (!ref.current?.contains(e.target as Node)) setOpen(false); };
    document.addEventListener("mousedown", close);
    return () => document.removeEventListener("mousedown", close);
  }, [open]);
  const count = (a?.pendingOrders ?? 0) + (a && a.lowStockVariants > 0 ? 1 : 0);
  return (
    <div className="admin-bell" ref={ref}>
      <button type="button" className="icon-btn" aria-label={`Thông báo${count ? ` (${count})` : ""}`} aria-expanded={open} onClick={() => setOpen(!open)}>
        <Icon name="bell" />{count > 0 && <span className="badge">{count > 99 ? "99+" : count}</span>}
      </button>
      {open && (
        <div className="admin-pop" role="menu">
          <b className="pop-title">Thông báo</b>
          {!a ? <p className="muted small">Đang tải…</p> : count === 0 ? <p className="muted small">Không có việc cần xử lý.</p> : (
            <>
              {a.pendingOrders > 0 && <Link href="/admin/don-hang?status=NEW" role="menuitem"><Icon name="receipt" /><span><b>{a.pendingOrders} đơn chờ xử lý</b><small>Chờ xác nhận / lấy hàng</small></span></Link>}
              {a.lowStockVariants > 0 && <Link href="/admin/kho" role="menuitem"><Icon name="warehouse" /><span><b>{a.lowStockVariants} biến thể sắp hết</b><small>Dưới ngưỡng cảnh báo tồn kho</small></span></Link>}
            </>
          )}
        </div>
      )}
    </div>
  );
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
        <Link href="/admin" className="admin-brand"><span className="brand-mark"><Icon name="sparkle" /></span><span><b>Hương Lưu</b><small>Quản trị</small></span></Link>
        <AdminNav />
        <div className="admin-sidebar-foot">
          <Link href="/" target="_blank"><Icon name="external" />Xem cửa hàng</Link>
          <a href={`${import.meta.env.VITE_API_PUBLIC_URL ?? "http://localhost:8080"}/swagger-ui.html`} target="_blank" rel="noreferrer"><Icon name="code" />Swagger API</a>
        </div>
      </aside>
      <div className="admin-body">
        <header className="admin-topbar">
          <button type="button" className="admin-menu-btn" aria-label="Mở menu" aria-expanded={open} onClick={() => setOpen(!open)}><Icon name="menu" /></button>
          <div className="crumb">{title}{sub && <span> / {sub}</span>}</div>
          <QuickSearch />
          <Link className="icon-btn hide-sm" href="/" target="_blank" title="Xem cửa hàng" aria-label="Xem cửa hàng"><Icon name="external" /></Link>
          <Notifications />
          <div className="admin-user">
            <span className="avatar" aria-hidden="true">{initials(user.fullName)}</span>
            <span className="who"><b>{user.fullName}</b><small title={user.email}>{user.role === "ADMIN" ? "Quản trị viên" : "Nhân viên"}</small></span>
          </div>
          <button type="button" className="icon-btn" onClick={async () => { await logout(); router.replace("/admin/dang-nhap"); }} title="Đăng xuất" aria-label="Đăng xuất">
            <Icon name="logout" />
          </button>
        </header>
        <main className="admin-main">{children}</main>
      </div>
      {open && <div className="admin-scrim" onClick={() => setOpen(false)} />}
    </div>
  );
}
