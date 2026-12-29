import Link from "@/components/Link";
import { useState } from "react";
import { formatVnd, TYPE_LABEL, type Deal, type DealItem } from "@/lib/api";
import { addToCart } from "@/lib/cart";
import { imgSize } from "@/lib/img";
import { useApi } from "@/lib/useApi";

const label = (i: DealItem) => `${i.brandName} ${i.productName} ${TYPE_LABEL[i.variantType]} ${i.volumeMl}ml`;
/** Không cộng dồn với flash sale: khách trả giá thấp hơn. */
const addOnPrice = (i: DealItem) => Math.min(i.dealPrice ?? i.currentPrice, i.currentPrice);
const comboPrice = (i: DealItem, percent: number) => Math.min(i.price - Math.floor((i.price * percent) / 100), i.currentPrice);

function Thumb({ i }: { i: DealItem }) {
  return <span className="thumb tiny">{i.imageUrl ? <img src={imgSize(i.imageUrl, 160)} alt="" width={60} height={60} loading="lazy" /> : <span className="placeholder">{i.brandName.slice(0, 1)}</span>}</span>;
}

function useAdd() {
  const [msg, setMsg] = useState<{ ok: boolean; text: string } | null>(null);
  const [busy, setBusy] = useState(false);
  async function add(skus: string[]) {
    setBusy(true); setMsg(null);
    try {
      for (const s of skus) await addToCart(s, 1);
      setMsg({ ok: true, text: "Đã thêm vào giỏ hàng" });
    } catch (e) { setMsg({ ok: false, text: (e as Error).message }); }
    finally { setBusy(false); }
  }
  const note = msg && <p role="status" className={`small ${msg.ok ? "ok" : "error"}`}>{msg.text}{msg.ok && <> · <Link href="/gio-hang">Xem giỏ hàng</Link></>}</p>;
  return { add, busy, note };
}

function AddOnDeal({ d, slug }: { d: Deal; slug: string }) {
  const mains = d.items.filter((i) => i.role === "MAIN" && i.productSlug === slug && i.available > 0);
  const addOns = d.items.filter((i) => i.role === "ADD_ON" && i.available > 0);
  const [mainSku, setMainSku] = useState(mains[0]?.sku);
  const [picked, setPicked] = useState<string[]>([]);
  const { add, busy, note } = useAdd();
  const main = mains.find((m) => m.sku === mainSku);
  if (!main || addOns.length === 0) return null;
  const max = d.maxPerMain ?? 1;
  const chosen = addOns.filter((i) => picked.includes(i.sku));
  const total = main.currentPrice + chosen.reduce((s, i) => s + addOnPrice(i), 0);
  const saving = chosen.reduce((s, i) => s + i.price - addOnPrice(i), 0);
  return (
    <section className="panel deal-box" aria-label={d.name}>
      <h2>Mua kèm deal sốc</h2>
      <p className="muted small">{d.name} · Mỗi sản phẩm chính được mua kèm tối đa {max} sản phẩm giá sốc</p>
      {mains.map((m) => (
        <label key={m.sku} className="deal-row">
          <input type="radio" name={`main-${d.id}`} checked={m.sku === mainSku} onChange={() => setMainSku(m.sku)} />
          <Thumb i={m} /><span className="grow">{label(m)} <span className="tag">Sản phẩm chính</span></span>
          <span className="price">{formatVnd(m.currentPrice)}</span>
        </label>
      ))}
      {addOns.map((i) => {
        const on = picked.includes(i.sku);
        return (
          <label key={i.sku} className="deal-row">
            <input type="checkbox" checked={on} disabled={!on && picked.length >= max}
              onChange={() => setPicked(on ? picked.filter((s) => s !== i.sku) : [...picked, i.sku])} />
            <Thumb i={i} /><span className="grow">{label(i)}</span>
            <span><s className="muted small">{formatVnd(i.price)}</s> <span className="price">{formatVnd(addOnPrice(i))}</span></span>
          </label>
        );
      })}
      <div className="deal-foot">
        <span>Tổng: <b className="big-price">{formatVnd(total)}</b>{saving > 0 && <span className="small accent block">Tiết kiệm {formatVnd(saving)}</span>}</span>
        <button type="button" className="primary" disabled={busy || chosen.length === 0} onClick={() => add([main.sku, ...picked])}>Mua kèm deal sốc</button>
      </div>
      {note}
    </section>
  );
}

function ComboDeal({ d }: { d: Deal }) {
  const { add, busy, note } = useAdd();
  const items = d.items.filter((i) => i.available > 0);
  if (items.length === 0) return null;
  return (
    <section className="panel deal-box" aria-label={d.name}>
      <h2>Combo khuyến mãi</h2>
      <p className="muted small">{d.name} · Mua từ {d.minQty} sản phẩm bất kỳ dưới đây, giảm {d.percent}%</p>
      {items.map((i) => (
        <div key={i.sku} className="deal-row">
          <Thumb i={i} /><Link className="grow" href={`/nuoc-hoa/${i.brandSlug}/${i.productSlug}`}>{label(i)}</Link>
          <span><s className="muted small">{formatVnd(i.price)}</s> <span className="price">{formatVnd(comboPrice(i, d.percent ?? 0))}</span></span>
          <button type="button" className="outline btn-sm" disabled={busy} onClick={() => add([i.sku])} aria-label={`Thêm ${label(i)} vào giỏ`}>Thêm</button>
        </div>
      ))}
      {note}
    </section>
  );
}

/** Deal đang chạy của sản phẩm. Giá cuối cùng do server tính ở giỏ hàng và bước thanh toán. */
export default function DealBox({ slug }: { slug: string }) {
  const deals = useApi<Deal[]>(`/deals?product=${encodeURIComponent(slug)}`).data ?? [];
  return <>{deals.map((d) => d.type === "ADD_ON" ? <AddOnDeal key={d.id} d={d} slug={slug} /> : <ComboDeal key={d.id} d={d} />)}</>;
}
