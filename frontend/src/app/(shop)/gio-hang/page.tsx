"use client";
import Icon from "@/components/Icon";
import Link from "next/link";
import { useEffect, useState } from "react";
import { formatVnd } from "@/lib/api";
import { loadCart, removeItem, setQty, type Cart } from "@/lib/cart";
import { imgSize } from "@/lib/img";

export default function CartPage() {
  const [cart, setCart] = useState<Cart | null>(null);
  const [loading, setLoading] = useState(true);
  const [err, setErr] = useState<string | null>(null);

  useEffect(() => { loadCart().then(setCart).finally(() => setLoading(false)); }, []);

  async function run(fn: () => Promise<Cart>) {
    setErr(null);
    try { setCart(await fn()); } catch (e) { setErr((e as Error).message); }
  }

  if (loading) return <p className="muted">Đang tải giỏ hàng…</p>;
  if (!cart || cart.items.length === 0) {
    return <div className="panel center empty"><p>Giỏ hàng của bạn còn trống</p><Link className="button primary" href="/">Mua sắm ngay</Link></div>;
  }
  const blocked = cart.items.some((i) => !i.sellable || i.qty > i.available);
  const saving = cart.items.reduce((s, i) => s + (i.listPrice - i.unitPrice) * i.qty, 0);

  return (
    <div className="cart-page">
      <div className="panel cart-head small muted"><span>Sản phẩm</span><span>Đơn giá</span><span>Số lượng</span><span>Số tiền</span><span>Thao tác</span></div>
      <div className="panel">
        {cart.items.map((i) => (
          <div key={i.sku} className="cart-row">
            <Link href={`/nuoc-hoa/${i.brandSlug}/${i.productSlug}`} className="cart-prod">
              <span className="thumb tiny">{i.imageUrl ? <img src={imgSize(i.imageUrl, 160)} alt="" width={80} height={80} /> : <span className="placeholder">{i.name.slice(0, 1)}</span>}</span>
              <span>
                {i.name}
                {i.flashSale && <span className="flash-tag inline"><Icon name="bolt" /> Flash sale</span>}
                {!i.sellable && <span className="error small block">Ngừng bán</span>}
                {i.sellable && i.qty > i.available && <span className="error small block">Chỉ còn {i.available}</span>}
              </span>
            </Link>
            <span>{i.listPrice > i.unitPrice && <s className="muted small">{formatVnd(i.listPrice)}</s>} {formatVnd(i.unitPrice)}</span>
            <span className="stepper">
              <button onClick={() => run(() => setQty(i.sku, Math.max(1, i.qty - 1)))} disabled={i.qty <= 1} aria-label="Giảm">−</button>
              <input value={i.qty} readOnly aria-label={`Số lượng ${i.name}`} />
              <button onClick={() => run(() => setQty(i.sku, Math.min(10, i.qty + 1)))} disabled={i.qty >= Math.min(10, i.available)} aria-label="Tăng">+</button>
            </span>
            <span className="price">{formatVnd(i.lineTotal)}</span>
            <button className="link danger" onClick={() => run(() => removeItem(i.sku))}>Xóa</button>
          </div>
        ))}
      </div>
      {err && <p className="error">{err}</p>}
      <div className="panel checkout-bar">
        <span className="muted small">Mã giảm giá nhập ở bước thanh toán</span>
        <span>Tổng ({cart.totalQty} sản phẩm): <b className="big-price">{formatVnd(cart.subtotal)}</b>
          {saving > 0 && <span className="small accent block">Tiết kiệm {formatVnd(saving)}</span>}</span>
        {blocked ? <span className="error small">Sửa các dòng báo lỗi trước</span>
          : <Link className="button primary" href="/thanh-toan">Mua hàng</Link>}
      </div>
    </div>
  );
}
