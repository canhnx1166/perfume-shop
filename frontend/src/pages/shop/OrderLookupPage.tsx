import Link from "@/components/Link";
import { useEffect, useState } from "react";
import OrderCard, { type OrderView } from "@/components/OrderCard";
import { api } from "@/lib/auth";
import { startPayment } from "@/lib/payment";
import ReviewImagePicker from "@/components/pdp/ReviewImagePicker";
import type { Reviewable } from "@/pages/shop/account/OrdersPage";

/** Khách vãng lai tra cứu đơn bằng mã + SĐT; đơn chờ thanh toán thì trả tiếp, đơn đã giao thì đánh giá sản phẩm. */
export default function OrderLookup() {
  const [code, setCode] = useState("");
  const [phone, setPhone] = useState("");
  const [order, setOrder] = useState<OrderView | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [reviewables, setReviewables] = useState<Reviewable[]>([]);
  useEffect(() => { setCode(new URLSearchParams(location.search).get("code") ?? ""); }, []);

  async function lookup(c: string, ph: string) {
    setErr(null); setOrder(null); setReviewables([]);
    const res = await fetch(`/api/v1/orders/${encodeURIComponent(c.trim())}?phone=${encodeURIComponent(ph)}`);
    if (!res.ok) { setErr("Không tìm thấy đơn với mã và số điện thoại này."); return; }
    const o: OrderView = await res.json();
    setOrder(o);
    if (o.status === "DELIVERED") {
      api<Reviewable[]>(`/orders/${encodeURIComponent(o.code)}/reviewables?phone=${encodeURIComponent(ph)}`).then(setReviewables).catch(() => {});
    }
  }

  async function pay() {
    if (!order) return;
    try { await startPayment(order.code, phone); } catch (e) { setErr((e as Error).message); }
  }

  return (
    <div>
      <form onSubmit={(e) => { e.preventDefault(); lookup(code, phone); }} className="panel row gap wrap">
        <h1 className="grow">Tra cứu đơn hàng</h1>
        <input name="code" placeholder="Mã đơn (PS…)" required value={code} onChange={(e) => setCode(e.target.value.toUpperCase())} />
        <input name="phone" placeholder="Số điện thoại đặt hàng" required value={phone} onChange={(e) => setPhone(e.target.value)} />
        <button className="primary">Tra cứu</button>
      </form>
      {err && <p className="error">{err}</p>}
      {order && <OrderCard o={order} actions={order.status === "PENDING_PAYMENT" && order.paymentStatus === "UNPAID"
        ? <button className="primary" onClick={pay}>Thanh toán</button> : undefined} />}
      {reviewables.length > 0 && (
        <section className="panel" id="danh-gia">
          <h2>Đánh giá sản phẩm đã mua</h2>
          <p className="small muted">Đánh giá hiện tên dạng rút gọn (VD "Nguyễn V*** A***"), không hiện số điện thoại.</p>
          {reviewables.map((r) => <GuestReviewForm key={r.productSlug} r={r} code={order!.code} phone={phone}
            onDone={() => setReviewables((list) => list.map((x) => x.productSlug === r.productSlug ? { ...x, reviewed: true } : x))} />)}
        </section>
      )}
    </div>
  );
}

function GuestReviewForm({ r, code, phone, onDone }: { r: Reviewable; code: string; phone: string; onDone: () => void }) {
  const [rating, setRating] = useState(5);
  const [content, setContent] = useState("");
  const [images, setImages] = useState<string[]>([]);
  const [err, setErr] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const link = `/nuoc-hoa/${r.brandSlug}/${r.productSlug}`;

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    setBusy(true); setErr(null);
    try {
      await api(`/orders/${encodeURIComponent(code)}/reviews`, { method: "POST", json: { phone, productSlug: r.productSlug, rating, content, images } });
      onDone();
    } catch (e) { setErr((e as Error).message); } finally { setBusy(false); }
  }

  if (r.reviewed) {
    return <p className="co-row"><span className="grow"><Link href={link}>{r.productName}</Link></span><span className="ok small">✓ Đã đánh giá · <Link href={`${link}#danh-gia`}>Xem</Link></span></p>;
  }
  return (
    <form className="review-form guest-review" onSubmit={submit}>
      <p><Link href={link}><b>{r.productName}</b></Link>{r.variantLabel && <span className="muted small"> · {r.variantLabel}</span>}</p>
      <div className="star-input" role="radiogroup" aria-label={`Chọn số sao cho ${r.productName}`}>
        {[1, 2, 3, 4, 5].map((s) => (
          <button key={s} type="button" role="radio" aria-checked={rating === s} onClick={() => setRating(s)}
            className={s <= rating ? "on" : ""} aria-label={`${s} sao`}>★</button>
        ))}
      </div>
      <textarea value={content} onChange={(e) => setContent(e.target.value)} maxLength={2000}
        placeholder="Mùi hương, độ lưu hương, độ tỏa… (không bắt buộc)" />
      <ReviewImagePicker value={images} onChange={setImages} guest={{ code, phone }} />
      {err && <p className="error">{err}</p>}
      <button className="primary" disabled={busy}>{busy ? "Đang gửi…" : "Gửi đánh giá"}</button>
    </form>
  );
}
