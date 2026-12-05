"use client";
import Icon from "@/components/Icon";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { logout } from "@/lib/auth";
import { loadCart } from "@/lib/cart";
import { useAuth } from "@/lib/useAuth";

interface Suggestion { type: "brand" | "product"; label: string; slug: string; brandSlug?: string }

const QUICK = ["Dior Sauvage", "Chiết 10ml", "Nước hoa nam", "Unisex", "Hương gỗ"];

export default function Header() {
  const router = useRouter();
  const user = useAuth();
  const [q, setQ] = useState("");
  const [open, setOpen] = useState(false);
  const [items, setItems] = useState<Suggestion[]>([]);
  const [active, setActive] = useState(-1);
  const [cartQty, setCartQty] = useState(0);
  const boxRef = useRef<HTMLFormElement>(null);

  useEffect(() => {
    const refresh = () => loadCart().then((c) => setCartQty(c?.totalQty ?? 0)).catch(() => {});
    refresh();
    window.addEventListener("cart-changed", refresh);
    return () => window.removeEventListener("cart-changed", refresh);
  }, []);

  // Gợi ý có debounce 200ms, bỏ kết quả cũ nếu người dùng gõ tiếp
  useEffect(() => {
    if (!q.trim()) { setItems([]); return; }
    const ctrl = new AbortController();
    const t = setTimeout(() => {
      fetch(`/api/v1/products/suggest?q=${encodeURIComponent(q.trim())}`, { signal: ctrl.signal })
        .then((r) => (r.ok ? r.json() : [])).then((d) => { setItems(d); setActive(-1); }).catch(() => {});
    }, 200);
    return () => { clearTimeout(t); ctrl.abort(); };
  }, [q]);

  useEffect(() => {
    const close = (e: MouseEvent) => { if (!boxRef.current?.contains(e.target as Node)) setOpen(false); };
    document.addEventListener("mousedown", close);
    return () => document.removeEventListener("mousedown", close);
  }, []);

  const hrefOf = (s: Suggestion) => (s.type === "brand" ? `/tim-kiem?brand=${s.slug}` : `/nuoc-hoa/${s.brandSlug}/${s.slug}`);

  function submit(e: React.FormEvent) {
    e.preventDefault();
    setOpen(false);
    if (active >= 0 && items[active]) { router.push(hrefOf(items[active])); return; }
    router.push(`/tim-kiem?q=${encodeURIComponent(q.trim())}`);
  }

  function onKey(e: React.KeyboardEvent) {
    if (e.key === "ArrowDown") { e.preventDefault(); setActive((a) => Math.min(a + 1, items.length - 1)); }
    if (e.key === "ArrowUp") { e.preventDefault(); setActive((a) => Math.max(a - 1, -1)); }
    if (e.key === "Escape") setOpen(false);
  }

  return (
    <header className="site-header">
      <div className="topbar">
        <div className="container topbar-inner">
          <span>Hàng chính hãng · Có hóa đơn nhập · Thanh toán khi nhận hàng</span>
          <nav>
            {(user?.role === "ADMIN" || user?.role === "STAFF") && <Link href="/admin" className="topbar-admin">Trang quản trị</Link>}
            <Link href="/don-hang">Tra cứu đơn</Link>
            {user === null && <><Link href="/dang-ky">Đăng ký</Link><Link href="/dang-nhap">Đăng nhập</Link></>}
            {user && (
              <details className="account-menu">
                <summary>{user.fullName}</summary>
                <div className="menu">
                  <Link href="/tai-khoan">Tài khoản của tôi</Link>
                  <Link href="/tai-khoan/don-hang">Đơn mua</Link>
                  <Link href="/tai-khoan/yeu-thich">Yêu thích</Link>
                  {(user.role === "ADMIN" || user.role === "STAFF") && <Link href="/admin">Trang quản trị</Link>}
                  <button type="button" onClick={async () => { await logout(); router.push("/"); }}>Đăng xuất</button>
                </div>
              </details>
            )}
          </nav>
        </div>
      </div>
      <div className="container header-main">
        <Link href="/" className="logo" aria-label="Trang chủ">
          <span className="logo-mark" aria-hidden><Icon name="sparkle" /></span> Hương Lưu
        </Link>
        <div className="search-wrap">
          <form ref={boxRef} className="search" role="search" onSubmit={submit}>
            <input value={q} onChange={(e) => { setQ(e.target.value); setOpen(true); }} onFocus={() => setOpen(true)}
              onKeyDown={onKey} placeholder="Tìm nước hoa, thương hiệu, nốt hương…" aria-label="Tìm kiếm" role="combobox" aria-autocomplete="list"
              aria-expanded={open && items.length > 0} aria-controls="search-suggest" autoComplete="off" />
            <button type="submit" aria-label="Tìm"><Icon name="search" /></button>
            {open && items.length > 0 && (
              <ul id="search-suggest" className="suggest" role="listbox">
                {items.map((s, i) => (
                  <li key={s.type + s.slug} role="option" aria-selected={i === active}>
                    <Link href={hrefOf(s)} onClick={() => setOpen(false)} className={i === active ? "active" : ""}>
                      {s.type === "brand" ? <><small>Thương hiệu</small> {s.label}</> : s.label}
                    </Link>
                  </li>
                ))}
              </ul>
            )}
          </form>
          <div className="quick-links">
            {QUICK.map((k) => <Link key={k} href={`/tim-kiem?q=${encodeURIComponent(k)}`}>{k}</Link>)}
          </div>
        </div>
        <Link href="/gio-hang" className="cart-link" aria-label={`Giỏ hàng, ${cartQty} sản phẩm`}>
          <Icon name="cart" />
          {cartQty > 0 && <span className="cart-count">{cartQty > 99 ? "99+" : cartQty}</span>}
        </Link>
      </div>
    </header>
  );
}
