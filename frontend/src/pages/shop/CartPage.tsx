import Icon from "@/components/Icon";
import Link from "@/components/Link";
import { useEffect, useMemo, useState } from "react";
import { formatVnd } from "@/lib/api";
import { api } from "@/lib/auth";
import { loadCart, removeItem, setQty, type Cart, type Quote } from "@/lib/cart";
import { saveUnselected, selectedSkus, unselectedSkus } from "@/lib/cartSelection";
import { imgSize } from "@/lib/img";

export default function CartPage() {
  const [cart, setCart] = useState<Cart | null>(null);
  const [loading, setLoading] = useState(true);
  const [err, setErr] = useState<string | null>(null);
  const [unselected, setUnselected] = useState(unselectedSkus);
  // Giá của các món đã chọn do server tính (deal mua kèm, combo, flash sale)
  const [quote, setQuote] = useState<Quote | null>(null);

  useEffect(() => { loadCart().then(setCart).finally(() => setLoading(false)); }, []);

  const selected = useMemo(() => (cart ? selectedSkus(cart, unselected) : []), [cart, unselected]);
  useEffect(() => {
    setQuote(null);
    if (!cart || selected.length === 0) return;
    let stale = false;
    api<Quote>("/orders/quote", { method: "POST", json: { cartId: cart.cartId, selectedSkus: selected } })
      .then((q) => { if (!stale) setQuote(q); }).catch((e) => { if (!stale) setErr((e as Error).message); });
    return () => { stale = true; };
  }, [cart, selected]);

  async function run(fn: () => Promise<Cart>) {
    setErr(null);
    try { setCart(await fn()); } catch (e) { setErr((e as Error).message); }
  }
  function choose(skus: string[]) { saveUnselected(skus); setUnselected(skus); }

  if (loading) return <p className="muted">Đang tải giỏ hàng…</p>;
  if (!cart || cart.items.length === 0) {
    return <div className="panel center empty"><p>Giỏ hàng của bạn còn trống</p><Link className="button primary" href="/">Mua sắm ngay</Link></div>;
  }
  const picked = cart.items.filter((i) => selected.includes(i.sku));
  const sellable = cart.items.filter((i) => i.sellable);
  const allPicked = sellable.length > 0 && picked.length === sellable.length;
  const blocked = picked.some((i) => i.qty > i.available);
  const pickedQty = picked.reduce((s, i) => s + i.qty, 0);
  const saving = quote?.items.reduce((s, i) => s + (i.listPrice - i.unitPrice) * i.qty, 0) ?? 0;
  const selectAll = (
    <label className="cart-all"><input type="checkbox" checked={allPicked} disabled={sellable.length === 0}
      onChange={() => choose(allPicked ? cart.items.map((i) => i.sku) : [])} /> Chọn tất cả ({sellable.length})</label>
  );

  return (
    <div className="cart-page">
      <div className="panel cart-head small muted"><span /><span>Sản phẩm</span><span>Đơn giá</span><span>Số lượng</span><span>Số tiền</span><span>Thao tác</span></div>
      <div className="panel">
        {cart.items.map((i) => {
          const on = selected.includes(i.sku);
          const parts = on ? quote?.items.filter((q) => q.sku === i.sku) ?? [] : [];
          const deals = parts.filter((p) => p.dealName);
          const lineTotal = parts.length > 0 ? parts.reduce((s, p) => s + p.lineTotal, 0) : i.lineTotal;
          const unit = parts.length === 1 ? parts[0].unitPrice : i.unitPrice;
          return (
            <div key={i.sku} className="cart-row">
              <input type="checkbox" checked={on} disabled={!i.sellable} aria-label={`Chọn ${i.name}`}
                onChange={() => choose(on ? [...unselected, i.sku] : unselected.filter((s) => s !== i.sku))} />
              <Link href={`/nuoc-hoa/${i.brandSlug}/${i.productSlug}`} className="cart-prod">
                <span className="thumb tiny">{i.imageUrl ? <img src={imgSize(i.imageUrl, 160)} alt="" width={80} height={80} /> : <span className="placeholder">{i.name.slice(0, 1)}</span>}</span>
                <span>
                  {i.name}
                  {i.flashSale && <span className="flash-tag inline"><Icon name="bolt" /> Flash sale</span>}
                  {deals.map((d) => <span key={d.unitPrice} className="deal-tag block">{d.dealName}: {d.qty} × {formatVnd(d.unitPrice)}</span>)}
                  {!i.sellable && <span className="error small block">Ngừng bán</span>}
                  {i.sellable && i.qty > i.available && <span className="error small block">Chỉ còn {i.available}</span>}
                </span>
              </Link>
              <span>{i.listPrice > unit && <s className="muted small">{formatVnd(i.listPrice)}</s>} {formatVnd(unit)}</span>
              <span className="stepper">
                <button onClick={() => run(() => setQty(i.sku, Math.max(1, i.qty - 1)))} disabled={i.qty <= 1} aria-label="Giảm">−</button>
                <input value={i.qty} readOnly aria-label={`Số lượng ${i.name}`} />
                <button onClick={() => run(() => setQty(i.sku, Math.min(10, i.qty + 1)))} disabled={i.qty >= Math.min(10, i.available)} aria-label="Tăng">+</button>
              </span>
              <span className="price">{formatVnd(lineTotal)}</span>
              <button className="link danger" onClick={() => run(() => removeItem(i.sku))}>Xóa</button>
            </div>
          );
        })}
      </div>
      {err && <p className="error">{err}</p>}
      <div className="panel checkout-bar">
        {selectAll}
        <span className="muted small">Mã giảm giá nhập ở bước thanh toán</span>
        <span>Tổng ({pickedQty} sản phẩm): <b className="big-price">{selected.length === 0 ? formatVnd(0) : quote ? formatVnd(quote.subtotal) : "…"}</b>
          {saving > 0 && <span className="small accent block">Tiết kiệm {formatVnd(saving)}</span>}</span>
        {selected.length === 0 ? <button className="primary" disabled>Chọn sản phẩm để mua</button>
          : blocked ? <span className="error small">Sửa các dòng báo lỗi trước</span>
          : <Link className="button primary" href="/thanh-toan">Mua hàng</Link>}
      </div>
    </div>
  );
}
