import { formatVnd, STATUS_LABEL, type OrderStatus } from "@/lib/api";
import { METHOD_LABEL, type PaymentMethod } from "@/lib/payment";

export interface OrderView {
  code: string; status: OrderStatus; paymentMethod: PaymentMethod; paymentStatus: "UNPAID" | "PAID" | "REFUNDED"; paymentProvider?: string; customerName: string; customerPhone: string;
  shippingAddress: { line1: string; ward?: string; district?: string; province: string }; note?: string;
  items: { sku: string; productName: string; unitPrice: number; listPrice?: number; qty: number; lineTotal: number }[];
  subtotal: number; discount: number; couponCode?: string; shippingFee: number; total: number;
  cancelReason?: string; createdAt: string; history: { status: OrderStatus; note?: string; at: string }[];
}

const STEPS: OrderStatus[] = ["NEW", "CONFIRMED", "SHIPPING", "DELIVERED"];
// Đơn trả trước: bước đầu là chờ thanh toán thay vì chờ shop gọi xác nhận
const PREPAID_STEPS: OrderStatus[] = ["PENDING_PAYMENT", "CONFIRMED", "SHIPPING", "DELIVERED"];

export function Timeline({ o }: { o: OrderView }) {
  if (o.status === "CANCELLED") {
    return <p className="error small">Đơn đã hủy{o.cancelReason ? `: ${o.cancelReason}` : ""}</p>;
  }
  const at = (s: OrderStatus) => o.history.find((h) => h.status === s)?.at;
  const steps = o.paymentMethod && o.paymentMethod !== "COD" ? PREPAID_STEPS : STEPS;
  const current = steps.indexOf(o.status);
  return (
    <ol className="timeline">
      {steps.map((s, i) => (
        <li key={s} className={i <= current ? "done" : ""}>
          <span className="dot" aria-hidden>{i <= current ? "✓" : i + 1}</span>
          <span>{STATUS_LABEL[s]}</span>
          {at(s) && <small className="muted">{new Date(at(s)!).toLocaleString("vi-VN")}</small>}
        </li>
      ))}
    </ol>
  );
}

export default function OrderCard({ o, actions }: { o: OrderView; actions?: React.ReactNode }) {
  return (
    <div className="panel order-card">
      <div className="order-head">
        <span>Mã đơn <b>{o.code}</b> · <span className="muted small">{new Date(o.createdAt).toLocaleString("vi-VN")}</span></span>
        <span className={`status s-${o.status}`}>{STATUS_LABEL[o.status]}</span>
      </div>
      <Timeline o={o} />
      {o.items.map((i) => (
        <div key={`${i.sku}-${i.unitPrice}`} className="co-row">
          <span className="grow">{i.productName} <span className="muted">× {i.qty}</span></span>
          <span>{i.listPrice && i.listPrice > i.unitPrice && <s className="muted small">{formatVnd(i.listPrice)} </s>}{formatVnd(i.lineTotal)}</span>
        </div>
      ))}
      <div className="order-foot">
        <span className="small muted">
          Giao tới: {o.customerName}, {o.customerPhone}, {[o.shippingAddress.line1, o.shippingAddress.district, o.shippingAddress.province].filter(Boolean).join(", ")}
          {o.couponCode && <> · Mã {o.couponCode} (−{formatVnd(o.discount)})</>} · Ship {formatVnd(o.shippingFee)}
          <br />Thanh toán: {METHOD_LABEL[o.paymentMethod] ?? o.paymentMethod} ·{" "}
          <span className={o.paymentStatus === "PAID" ? "ok" : o.status === "CANCELLED" ? "" : "accent"}>
            {o.paymentStatus === "PAID" ? "Đã thanh toán" : o.paymentStatus === "REFUNDED" ? "Đã hoàn tiền" : "Chưa thanh toán"}
          </span>
        </span>
        <span>Thành tiền: <b className="big-price">{formatVnd(o.total)}</b></span>
      </div>
      {actions && <div className="row gap end">{actions}</div>}
    </div>
  );
}
