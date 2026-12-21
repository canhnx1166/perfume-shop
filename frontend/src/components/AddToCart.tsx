import Icon from "@/components/Icon";
import Link from "@/components/Link";
import { useRouter } from "@/lib/router";
import { useEffect, useState } from "react";
import Countdown from "./Countdown";
import { addToCart } from "@/lib/cart";
import { selectOnly } from "@/lib/cartSelection";
import { discountPercent, formatVnd, TYPE_LABEL, type PublicCoupon, type ShopInfo, type Variant } from "@/lib/api";

export const SAVED_COUPON_KEY = "perfume_saved_coupon";
const MAX_PER_ORDER = 10;

const vndShort = (n: number) => n >= 1_000_000 ? `${(n / 1_000_000).toString().replace(".", ",")}tr` : `${Math.round(n / 1000)}k`;
const couponLabel = (c: PublicCoupon) => c.type === "PERCENT" ? `Giảm ${c.value}%` : `Giảm ₫${vndShort(c.value)}`;
const dayMonth = (d: Date) => d.toLocaleDateString("vi-VN", { day: "2-digit", month: "2-digit" });

/**
 * Khối mua hàng kiểu Shopee: giá (giá gốc gạch, % giảm), flash sale, mã giảm giá của shop, vận chuyển,
 * chọn dung tích, số lượng (giới hạn theo tồn kho), Thêm vào giỏ / Mua ngay. Trên điện thoại có thanh mua dính đáy màn hình.
 */
export default function AddToCart({ variants, coupons = [], shop }: { variants: Variant[]; coupons?: PublicCoupon[]; shop?: ShopInfo | null }) {
  const router = useRouter();
  const firstAvailable = variants.find((v) => v.available > 0) ?? variants[0];
  const [sku, setSku] = useState(firstAvailable?.sku);
  const [qty, setQty] = useState(1);
  const [msg, setMsg] = useState<{ ok: boolean; text: string } | null>(null);
  const [busy, setBusy] = useState(false);
  const [saved, setSaved] = useState<string | null>(() => localStorage.getItem(SAVED_COUPON_KEY));
  const [qtyWarn, setQtyWarn] = useState<string | null>(null);
  useEffect(() => { if (msg?.ok) { const t = setTimeout(() => setMsg(null), 3500); return () => clearTimeout(t); } }, [msg]);

  const v = variants.find((x) => x.sku === sku);
  const price = v?.flashPrice ?? v?.price;
  const list = v?.flashPrice ? v.price : v?.compareAtPrice;
  const off = discountPercent(price, list ?? undefined);
  // Không cho chọn quá tồn kho thật (available đã trừ hàng giữ chỗ) và quá giới hạn mỗi đơn
  const maxQty = Math.min(MAX_PER_ORDER, v?.available ?? 0);
  const soldOut = !v || v.available <= 0;
  const prices = variants.map((x) => x.flashPrice ?? x.price);
  const lo = Math.min(...prices), hi = Math.max(...prices);

  function changeQty(n: number) {
    if (n > maxQty) {
      setQtyWarn(maxQty < MAX_PER_ORDER ? `Chỉ còn ${maxQty} sản phẩm` : `Tối đa ${MAX_PER_ORDER} sản phẩm mỗi đơn`);
      n = maxQty;
    } else setQtyWarn(null);
    setQty(Math.max(1, n));
  }

  async function add(buyNow: boolean) {
    if (!sku) return;
    setBusy(true); setMsg(null);
    try {
      const cart = await addToCart(sku, qty);
      if (buyNow) { selectOnly(cart, [sku]); router.push("/gio-hang"); }
      else setMsg({ ok: true, text: "Sản phẩm đã được thêm vào giỏ hàng" });
    } catch (e) { setMsg({ ok: false, text: (e as Error).message }); }
    finally { setBusy(false); }
  }

  function save(code: string) {
    localStorage.setItem(SAVED_COUPON_KEY, code);
    setSaved(code);
  }

  const now = new Date();
  const eta = [2, 4].map((d) => new Date(now.getTime() + d * 86_400_000));
  const subtotal = (price ?? 0) * qty;

  return (
    <div className="buy-box">
      {v?.flashPrice && v.flashEndsAt && (
        <div className="flash-strip">
          <b><Icon name="bolt" /> FLASH SALE</b>
          <span className="flash-right"><span>Kết thúc sau</span><Countdown to={v.flashEndsAt} /></span>
        </div>
      )}
      <div className={`price-box${v?.flashPrice ? " flash" : ""}`}>
        {list && list > (price ?? 0) && <s className="muted">{formatVnd(list)}</s>}
        <span className="big-price">{v ? formatVnd(price) : lo === hi ? formatVnd(lo) : `${formatVnd(lo)} - ${formatVnd(hi)}`}</span>
        {off > 0 && <span className="off-badge">{off}% GIẢM</span>}
        {v?.flashPrice && v.flashRemaining != null && <span className="small flash-left">Còn {v.flashRemaining} suất giá sốc</span>}
      </div>

      {coupons.length > 0 && (
        <div className="row-field">
          <span className="label">Mã giảm giá của shop</span>
          <div className="voucher-row">
            {coupons.slice(0, 4).map((c) => (
              <button type="button" key={c.code} className={`voucher-tag${saved === c.code ? " saved" : ""}`} onClick={() => save(c.code)}
                title={`${c.code}${c.description ? ` · ${c.description}` : ""} · Đơn từ ${formatVnd(c.minSubtotal)}${c.maxDiscount ? ` · Tối đa ${formatVnd(c.maxDiscount)}` : ""}`}>
                {couponLabel(c)}{saved === c.code ? " · Đã lưu" : ""}
              </button>
            ))}
            {saved && <span className="muted small">Mã {saved} sẽ tự điền ở bước thanh toán</span>}
          </div>
        </div>
      )}

      <div className="row-field align-top">
        <span className="label">Vận chuyển</span>
        <div className="ship-info">
          <p><span className="ship-icon" aria-hidden>🚚</span> Dự kiến nhận <b>{dayMonth(eta[0])} - {dayMonth(eta[1])}</b></p>
          {shop && (
            <p className="muted small">
              {subtotal >= shop.shipping.freeThreshold
                ? <span className="ok">Miễn phí vận chuyển cho đơn này</span>
                : <>Phí vận chuyển {formatVnd(shop.shipping.flatFee)} · <b className="ok">Miễn phí</b> cho đơn từ {formatVnd(shop.shipping.freeThreshold)}</>}
            </p>
          )}
        </div>
      </div>

      <div className="row-field">
        <span className="label">An tâm mua sắm</span>
        <span className="small assure-inline">🛡️ Chính hãng, có hóa đơn nhập · Kiểm tra hàng trước khi thanh toán (COD)</span>
      </div>

      <div className="row-field align-top">
        <span className="label">Dung tích</span>
        <div className="variants" role="radiogroup" aria-label="Chọn dung tích">
          {variants.map((x) => (
            <button key={x.sku} type="button" role="radio" aria-checked={x.sku === sku}
              className={x.sku === sku ? "variant-opt selected" : "variant-opt"} disabled={x.available <= 0}
              title={x.available <= 0 ? "Hết hàng" : `${formatVnd(x.flashPrice ?? x.price)} · còn ${x.available}`}
              onClick={() => { setSku(x.sku); setQty(1); setQtyWarn(null); }}>
              {TYPE_LABEL[x.type]} {x.volumeMl}ml{x.flashPrice ? <> <Icon name="bolt" label="Flash sale" /></> : null}
            </button>
          ))}
        </div>
      </div>
      <div className="row-field">
        <span className="label">Số lượng</span>
        <div className="qty-line">
          <div className="stepper">
            <button type="button" onClick={() => changeQty(qty - 1)} disabled={qty <= 1 || soldOut} aria-label="Giảm">−</button>
            <input value={qty} inputMode="numeric" aria-label="Số lượng" disabled={soldOut}
              onChange={(e) => changeQty(Number(e.target.value.replace(/\D/g, "")) || 1)} />
            <button type="button" onClick={() => changeQty(qty + 1)} disabled={qty >= maxQty || soldOut} aria-label="Tăng">+</button>
          </div>
          <span className="muted small">{soldOut ? "Hết hàng" : `${v!.available} sản phẩm có sẵn`}</span>
        </div>
      </div>
      {qtyWarn && <p className="error small qty-warn" role="alert">{qtyWarn}</p>}

      <div className="buy-actions">
        <button className="outline add-cart" onClick={() => add(false)} disabled={busy || soldOut}><Icon name="cart" /> Thêm vào giỏ hàng</button>
        <button className="primary" onClick={() => add(true)} disabled={busy || soldOut}>{soldOut ? "Hết hàng" : "Mua ngay"}</button>
      </div>
      {msg && (
        <p role="status" className={msg.ok ? "ok toast-line" : "error"}>
          {msg.text}{msg.ok && <> · <Link href="/gio-hang">Xem giỏ hàng</Link></>}
        </p>
      )}

      <div className="pdp-mobile-bar">
        <button className="outline" onClick={() => add(false)} disabled={busy || soldOut}><Icon name="cart" /> Thêm vào giỏ</button>
        <button className="primary" onClick={() => add(true)} disabled={busy || soldOut}>
          {soldOut ? "Hết hàng" : <>Mua ngay<small>{formatVnd(subtotal)}</small></>}
        </button>
      </div>
    </div>
  );
}
