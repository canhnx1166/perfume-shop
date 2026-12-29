import { useCallback, useEffect, useState } from "react";
import { useLocation } from "react-router";
import OrderCard, { type OrderView } from "@/components/OrderCard";
import { api } from "@/lib/auth";
import { STATUS_LABEL, type OrderStatus, type Page } from "@/lib/api";
import Icon from "@/components/Icon";
import { Alerts, EmptyState, Loading, PageHeader, Pager } from "@/components/admin/ui";

const TABS: (OrderStatus | "")[] = ["", "NEW", "PENDING_PAYMENT", "CONFIRMED", "SHIPPING", "DELIVERED", "CANCELLED"];
const NEXT: Partial<Record<OrderStatus, { to: OrderStatus; label: string }[]>> = {
  NEW: [{ to: "CONFIRMED", label: "Xác nhận" }, { to: "CANCELLED", label: "Hủy" }],
  PENDING_PAYMENT: [{ to: "CANCELLED", label: "Hủy" }],
  CONFIRMED: [{ to: "SHIPPING", label: "Giao cho vận chuyển" }, { to: "CANCELLED", label: "Hủy" }],
  SHIPPING: [{ to: "DELIVERED", label: "Đã giao + thu tiền" }],
};

/** Cảnh báo từ risk-service (Kafka); chỉ để tham khảo, không tự hủy đơn. */
type OrderAlert = { orderCode: string; rule: string; orderCount: number; windowMinutes: number };

export default function AdminOrders() {
  const [tab, setTab] = useState<OrderStatus | "">("");
  const [q, setQ] = useState("");
  const [query, setQuery] = useState("");
  const [p, setP] = useState(0);
  const [page, setPage] = useState<Page<OrderView> | null>(null);
  const [counts, setCounts] = useState<Record<string, number>>({});
  const [err, setErr] = useState<string | null>(null);
  const [alerts, setAlerts] = useState<OrderAlert[]>([]);

  useEffect(() => {
    const u = new URLSearchParams(location.search);
    const s = u.get("status"); if (s) setTab(s as OrderStatus);
  }, []);
  // ô tìm kiếm trên thanh trên cùng: /admin/don-hang?q=...
  const { search } = useLocation();
  useEffect(() => { const k = new URLSearchParams(search).get("q"); if (k !== null) { setQ(k); setQuery(k); setP(0); } }, [search]);
  const load = useCallback(() => {
    const params = new URLSearchParams({ page: String(p), size: "10" });
    if (tab) params.set("status", tab);
    if (query) params.set("q", query);
    api<Page<OrderView>>(`/admin/orders?${params}`).then(setPage).catch((e) => setErr(e.message));
    api<Record<string, number>>("/admin/orders/counts").then(setCounts).catch(() => {});
    api<OrderAlert[]>("/admin/order-alerts").then(setAlerts).catch(() => {});
  }, [tab, p, query]);
  useEffect(load, [load]);

  async function markPaid(o: OrderView) {
    const what = o.paymentMethod === "BANK_TRANSFER" ? `khoản chuyển khoản nội dung "${o.code}"` : "tiền của đơn này";
    if (!confirm(`Đã đối chiếu sao kê/cổng và nhận đủ ${new Intl.NumberFormat("vi-VN").format(o.total)}₫ — ${what}?`)) return;
    setErr(null);
    try { await api(`/admin/orders/${o.code}/mark-paid`, { method: "POST" }); load(); }
    catch (e) { setErr((e as Error).message); }
  }

  async function move(code: string, to: OrderStatus) {
    let note: string | null = null;
    if (to === "CANCELLED") { note = prompt("Lý do hủy?", "Khách không nghe máy"); if (note === null) return; }
    setErr(null);
    try { await api(`/admin/orders/${code}/status`, { method: "PATCH", json: { status: to, note } }); load(); }
    catch (e) { setErr((e as Error).message); }
  }

  return (
    <div>
      <PageHeader title="Đơn hàng" description="Xác nhận, giao vận chuyển và hoàn tất đơn. Đơn hủy sẽ trả lại tồn kho." />
      <form className="toolbar" role="search" onSubmit={(e) => { e.preventDefault(); setP(0); setQuery(q.trim()); }}>
        <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Tìm theo mã đơn, số điện thoại hoặc tên khách" aria-label="Tìm đơn hàng" />
        <button className="outline"><Icon name="search" />Tìm</button>
        {page && <span className="count">{page.totalElements} đơn</span>}
      </form>
      <div className="tabs" role="tablist">
        {TABS.map((t) => (
          <button key={t} role="tab" aria-selected={tab === t} className={tab === t ? "tab active" : "tab"} onClick={() => { setTab(t); setP(0); }}>
            {t ? STATUS_LABEL[t] : "Tất cả"} {t && <span className="count">{counts[t] ?? 0}</span>}
          </button>
        ))}
      </div>
      <Alerts err={err} />
      {alerts.length > 0 && (
        <section className="panel" aria-label="Đơn cần kiểm tra">
          <h2>Đơn cần kiểm tra ({alerts.length})</h2>
          <p className="small muted">Nên gọi khách trước khi xác nhận. Hệ thống không tự hủy đơn.</p>
          <ul>
            {alerts.map((a) => (
              <li key={a.orderCode + a.rule}>
                <button className="link" onClick={() => { setTab(""); setP(0); setQ(a.orderCode); setQuery(a.orderCode); }}>{a.orderCode}</button>
                {" "}đơn COD thứ {a.orderCount} cùng số điện thoại trong {a.windowMinutes} phút
              </li>
            ))}
          </ul>
        </section>
      )}
      {!page && <Loading />}
      {page?.content.length === 0 && <section className="panel"><EmptyState title="Không có đơn hàng">{query ? "Không tìm thấy đơn phù hợp." : "Chưa có đơn ở trạng thái này."}</EmptyState></section>}
      {page?.content.map((o) => (
        <OrderCard key={o.code} o={o} actions={<>
          {o.status === "PENDING_PAYMENT" && o.paymentStatus === "UNPAID" && (
            <button className="primary" onClick={() => markPaid(o)}>{o.paymentMethod === "BANK_TRANSFER" ? "Đã nhận chuyển khoản" : "Xác nhận đã nhận tiền"}</button>
          )}
          {NEXT[o.status]?.map((n) => (
            <button key={n.to} className={n.to === "CANCELLED" ? "outline" : "primary"} onClick={() => move(o.code, n.to)}>
              {n.to === "DELIVERED" && o.paymentStatus === "PAID" ? "Đã giao" : n.label}
            </button>
          ))}
        </>} />
      ))}
      {page && page.totalPages > 1 && <section className="panel card-flush"><Pager page={p} totalPages={page.totalPages} onChange={setP} /></section>}
    </div>
  );
}
