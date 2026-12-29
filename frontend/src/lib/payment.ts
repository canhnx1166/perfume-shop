import { api } from "@/lib/auth";
import type { OrderStatus } from "@/lib/api";

export type PaymentMethod = "COD" | "MOMO" | "ZALOPAY" | "BANK_TRANSFER" | "CARD";

export const METHOD_LABEL: Record<PaymentMethod, string> = {
  COD: "Thanh toán khi nhận hàng", MOMO: "Ví MoMo", ZALOPAY: "ZaloPay", BANK_TRANSFER: "Chuyển khoản", CARD: "Thẻ tín dụng/ghi nợ",
};

export interface MethodInfo { method: PaymentMethod; label: string; description: string; provider?: string }
export interface BankTransfer { bankName?: string; bin: string; accountNo: string; accountName: string; amount: number; content: string; qrUrl: string }
export interface CheckoutResponse { orderCode: string; method: PaymentMethod; provider: string; checkoutUrl?: string; bank?: BankTransfer }
export interface PaymentState {
  orderCode: string; method: PaymentMethod; status: OrderStatus; paymentStatus: "UNPAID" | "PAID" | "REFUNDED";
  total: number; provider?: string; bank?: BankTransfer;
}

/**
 * Đơn đang thanh toán: lưu sessionStorage (chỉ trong tab này) để khi cổng chuyển về /thanh-toan/ket-qua
 * trang biết hỏi trạng thái đơn nào với SĐT nào. Không đưa SĐT lên URL.
 */
const KEY = "perfume_pending_payment";
export function rememberPayment(code: string, phone: string) { sessionStorage.setItem(KEY, JSON.stringify({ code, phone })); }
export function pendingPayment(): { code: string; phone: string } | null {
  try { return JSON.parse(sessionStorage.getItem(KEY) ?? "null"); } catch { return null; }
}

/** Tạo phiên thanh toán; có link cổng thì chuyển trang, chuyển khoản đối soát tay thì về trang kết quả để hiện mã QR. */
export async function startPayment(code: string, phone: string, method?: PaymentMethod) {
  rememberPayment(code, phone);
  const r = await api<CheckoutResponse>(`/payments/${encodeURIComponent(code)}/checkout`, { method: "POST", json: { phone, method: method ?? null } });
  if (r.checkoutUrl) window.location.assign(r.checkoutUrl);
  else window.location.assign(`/thanh-toan/ket-qua?code=${encodeURIComponent(r.orderCode)}`);
}

export function getPaymentState(code: string, phone?: string) {
  const q = phone ? `?phone=${encodeURIComponent(phone)}` : "";
  return api<PaymentState>(`/payments/${encodeURIComponent(code)}/status${q}`);
}

/**
 * Cổng chuyển trình duyệt về kèm tham số có chữ ký: nhận ra cổng theo tên tham số rồi nhờ backend kiểm chữ ký.
 * null = không phải trang cổng chuyển về (VD chuyển khoản, hoặc khách mở lại trang).
 */
export function gatewayReturn(params: URLSearchParams): { provider: string; path: string } | null {
  const qs = params.toString();
  if (params.has("vnp_TxnRef")) return { provider: "vnpay", path: `/payments/vnpay/return?${qs}` };
  if (params.has("partnerCode") && params.has("signature")) return { provider: "momo", path: `/payments/momo/return?${qs}` };
  if (params.has("apptransid") && params.has("checksum")) return { provider: "zalopay", path: `/payments/zalopay/return?${qs}` };
  if (params.has("orderCode") && params.has("id")) return { provider: "payos", path: `/payments/payos/return?orderCode=${encodeURIComponent(params.get("orderCode")!)}` };
  return null;
}
