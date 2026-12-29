import Link from "@/components/Link";
import { useCallback, useEffect, useState } from "react";
import OrderCard, { type OrderView } from "@/components/OrderCard";
import { api } from "@/lib/auth";
import { addToCart } from "@/lib/cart";
import { STATUS_LABEL, type OrderStatus, type Page } from "@/lib/api";
import { startPayment } from "@/lib/payment";

export interface Reviewable { orderCode: string; productSlug: string; brandSlug: string; productName: string; variantLabel?: string; reviewed: boolean }

const TABS: (OrderStatus | "")[] = ["", "NEW", "PENDING_PAYMENT", "CONFIRMED", "SHIPPING", "DELIVERED", "CANCELLED"];

export default function MyOrders() {
  const [tab, setTab] = useState<OrderStatus | "">("");
  const [page, setPage] = useState<Page<OrderView> | null>(null);
  const [counts, setCounts] = useState<Record<string, number>>({});
  const [p, setP] = useState(0);
  const [err, setErr] = useState<string | null>(null);
  const [reviewables, setReviewables] = useState<Reviewable[]>([]);
  useEffect(() => { api<Reviewable[]>("/me/reviewables").then(setReviewables).catch(() => {}); }, []);

  const load = useCallback(() => {
    const q = new URLSearchParams({ page: String(p), size: "5" });
    if (tab) q.set("status", tab);
    api<Page<OrderView>>(`/me/orders?${q}`).then(setPage).catch((e) => setErr(e.message));
    api<Record<string, number>>("/me/orders/counts").then(setCounts).catch(() => {});
  }, [tab, p]);
  useEffect(load, [load]);

  async function cancel(code: string) {
    const reason = prompt("Lý do hủy đơn?", "Đổi ý");
    if (reason === null) return;
    try { await api(`/me/orders/${code}/cancel`, { method: "POST", json: { reason } }); load(); }
    catch (e) { setErr((e as Error).message); }
  }
  async function pay(o: OrderView) {
    setErr(null);
    try { await startPayment(o.code, o.customerPhone); } catch (e) { setErr((e as Error).message); }
  }
  async function buyAgain(o: OrderView) {
    try { for (const i of o.items) await addToCart(i.sku, i.qty); location.href = "/gio-hang"; }
    catch (e) { setErr((e as Error).message); }
  }

  return (
    <div>
      <div className="tabs panel">
        {TABS.map((t) => (
          <button key={t} className={tab === t ? "tab active" : "tab"} onClick={() => { setTab(t); setP(0); }}>
            {t ? STATUS_LABEL[t] : "Tất cả"}{t && counts[t] ? ` (${counts[t]})` : ""}
          </button>
        ))}
      </div>
      {err && <p className="error">{err}</p>}
      {page?.content.length === 0 && <div className="panel center"><p className="muted">Chưa có đơn hàng.</p><Link href="/">Mua sắm ngay</Link></div>}
      {page?.content.map((o) => (
        <OrderCard key={o.code} o={o} actions={<>
          {o.status === "DELIVERED" && reviewables.filter((r) => r.orderCode === o.code).map((r) => r.reviewed
            ? <span key={r.productSlug} className="small muted">✓ Đã đánh giá {r.productName}</span>
            : <Link key={r.productSlug} className="button outline" href={`/nuoc-hoa/${r.brandSlug}/${r.productSlug}#danh-gia`}>★ Đánh giá {r.productName}</Link>)}
          {o.status === "PENDING_PAYMENT" && o.paymentStatus === "UNPAID" && <button className="primary" onClick={() => pay(o)}>Thanh toán</button>}
          {(o.status === "NEW" || o.status === "PENDING_PAYMENT") && <button className="outline" onClick={() => cancel(o.code)}>Hủy đơn</button>}
          {(o.status === "DELIVERED" || o.status === "CANCELLED") && <button className="primary" onClick={() => buyAgain(o)}>Mua lại</button>}
        </>} />
      ))}
      {page && page.totalPages > 1 && (
        <div className="pager"><button disabled={p === 0} onClick={() => setP(p - 1)}>‹</button><span>{p + 1}/{page.totalPages}</span>
          <button disabled={p >= page.totalPages - 1} onClick={() => setP(p + 1)}>›</button></div>
      )}
    </div>
  );
}
