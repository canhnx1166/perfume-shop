"use client";
import Icon from "@/components/Icon";
import { useRouter } from "next/navigation";
import { useState } from "react";
import Countdown from "./Countdown";
import { addToCart } from "@/lib/cart";
import { discountPercent, formatVnd, TYPE_LABEL, type Variant } from "@/lib/api";

export default function AddToCart({ variants }: { variants: Variant[] }) {
  const router = useRouter();
  const firstAvailable = variants.find((v) => v.available > 0) ?? variants[0];
  const [sku, setSku] = useState(firstAvailable?.sku);
  const [qty, setQty] = useState(1);
  const [msg, setMsg] = useState<{ ok: boolean; text: string } | null>(null);
  const [busy, setBusy] = useState(false);
  const v = variants.find((x) => x.sku === sku);
  const price = v?.flashPrice ?? v?.price;
  const list = v?.flashPrice ? v.price : v?.compareAtPrice;
  const maxQty = Math.min(10, v?.available ?? 0);

  async function add(buyNow: boolean) {
    if (!sku) return;
    setBusy(true); setMsg(null);
    try {
      await addToCart(sku, qty);
      if (buyNow) router.push("/gio-hang");
      else setMsg({ ok: true, text: "Đã thêm vào giỏ hàng" });
    } catch (e) { setMsg({ ok: false, text: (e as Error).message }); }
    finally { setBusy(false); }
  }

  return (
    <div className="buy-box">
      {v?.flashPrice && v.flashEndsAt && (
        <div className="flash-strip">
          <b><Icon name="bolt" /> FLASH SALE</b><span>Kết thúc sau</span><Countdown to={v.flashEndsAt} />
          {v.flashRemaining != null && <span className="small">Còn {v.flashRemaining} suất</span>}
        </div>
      )}
      <div className="price-box">
        {list && list > (price ?? 0) && <s className="muted">{formatVnd(list)}</s>}
        <span className="big-price">{formatVnd(price)}</span>
        {discountPercent(price, list ?? undefined) > 0 && <span className="off-tag inline">-{discountPercent(price, list ?? undefined)}%</span>}
      </div>
      <div className="row-field">
        <span className="label">Dung tích</span>
        <div className="variants" role="radiogroup" aria-label="Chọn dung tích">
          {variants.map((x) => (
            <button key={x.sku} type="button" role="radio" aria-checked={x.sku === sku}
              className={x.sku === sku ? "chip selected" : "chip"} disabled={x.available <= 0}
              onClick={() => { setSku(x.sku); setQty(1); }}>
              {TYPE_LABEL[x.type]} {x.volumeMl}ml{x.flashPrice ? <> <Icon name="bolt" label="Flash sale" /></> : null}
            </button>
          ))}
        </div>
      </div>
      <div className="row-field">
        <span className="label">Số lượng</span>
        <div className="stepper">
          <button type="button" onClick={() => setQty((q) => Math.max(1, q - 1))} disabled={qty <= 1} aria-label="Giảm">−</button>
          <input value={qty} inputMode="numeric" aria-label="Số lượng"
            onChange={(e) => setQty(Math.max(1, Math.min(maxQty || 1, Number(e.target.value.replace(/\D/g, "")) || 1)))} />
          <button type="button" onClick={() => setQty((q) => Math.min(maxQty, q + 1))} disabled={qty >= maxQty} aria-label="Tăng">+</button>
        </div>
        <span className="muted small">{v && v.available > 0 ? `${v.available} sản phẩm có sẵn` : "Hết hàng"}</span>
      </div>
      <div className="buy-actions">
        <button className="outline" onClick={() => add(false)} disabled={busy || !v || v.available <= 0}><Icon name="cart" /> Thêm vào giỏ</button>
        <button className="primary" onClick={() => add(true)} disabled={busy || !v || v.available <= 0}>Mua ngay</button>
      </div>
      {msg && <p role="status" className={msg.ok ? "ok" : "error"}>{msg.text}</p>}
    </div>
  );
}
