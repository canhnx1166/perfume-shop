import Link from "@/components/Link";
import { useEffect, useRef, useState } from "react";
import { api } from "@/lib/auth";
import { formatVnd } from "@/lib/api";
import { useAuth } from "@/lib/useAuth";
import {
  gatewayReturn, getPaymentState, METHOD_LABEL, pendingPayment, startPayment,
  type MethodInfo, type PaymentMethod, type PaymentState,
} from "@/lib/payment";

/**
 * /thanh-toan/ket-qua: cổng chuyển khách về đây kèm tham số có chữ ký.
 * 1) gửi tham số cho backend kiểm chữ ký (thành công thì đơn được xác nhận ngay, không chờ IPN);
 * 2) hỏi trạng thái đơn vài giây một lần (backend tự tra cứu cổng nếu IPN chưa tới) tới khi PAID hoặc hết lượt;
 * chuyển khoản VietQR: hiện mã QR + nội dung chuyển khoản và chờ shop xác nhận.
 */
export default function PaymentResultPage() {
  const user = useAuth();
  const [state, setState] = useState<PaymentState | null>(null);
  const [failed, setFailed] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const [methods, setMethods] = useState<MethodInfo[]>([]);
  const [busy, setBusy] = useState(false);
  const [copied, setCopied] = useState<string | null>(null);
  const started = useRef(false);
  const pending = pendingPayment();

  useEffect(() => {
    if (user === undefined || started.current) return;
    started.current = true;
    const params = new URLSearchParams(location.search);
    let stop = false;
    let code = params.get("code") ?? pending?.code ?? null;
    const phone = pending?.phone;

    (async () => {
      const ret = gatewayReturn(params);
      if (ret) {
        try {
          const r = await api<{ orderCode: string; success: boolean }>(ret.path);
          code = r.orderCode;
          if (!r.success) setFailed(true);
        } catch (e) { setErr((e as Error).message); }
        // Bỏ tham số của cổng khỏi URL: F5 không gửi lại, link chia sẻ không lộ dữ liệu giao dịch
        history.replaceState(null, "", `/thanh-toan/ket-qua?code=${encodeURIComponent(code ?? "")}`);
      }
      if (!code) { setErr("Không tìm thấy đơn đang thanh toán. Bạn có thể tra cứu đơn bằng mã đơn và số điện thoại."); return; }
      if (!user && !phone) { setErr(`Mở trang tra cứu để xem đơn ${code}.`); return; }
      // Hỏi trạng thái: 3 giây/lần trong ~1 phút (chuyển khoản: 5 giây/lần trong 15 phút)
      for (let i = 0; i < 300 && !stop; i++) {
        try {
          const s = await getPaymentState(code, phone);
          setState(s);
          const bank = s.provider === "bank";
          if (s.paymentStatus !== "UNPAID" || s.status === "CANCELLED" || (!bank && i >= 20)) break;
          await new Promise((r) => setTimeout(r, bank ? 5000 : 3000));
          if (bank && i >= 180) break;
        } catch (e) { setErr((e as Error).message); break; }
      }
    })();
    fetch("/api/v1/payments/methods").then((r) => r.json()).then(setMethods).catch(() => {});
    return () => { stop = true; };
  }, [user]); // eslint-disable-line react-hooks/exhaustive-deps

  async function retry(m: PaymentMethod) {
    if (!state) return;
    setBusy(true); setErr(null);
    try { await startPayment(state.orderCode, pending?.phone ?? "", m); }
    catch (e) { setErr((e as Error).message); setBusy(false); }
  }

  function copy(label: string, text: string) {
    navigator.clipboard?.writeText(text).then(() => { setCopied(label); setTimeout(() => setCopied(null), 1500); });
  }

  const orderLink = user ? "/tai-khoan/don-hang" : `/don-hang?code=${state?.orderCode ?? pending?.code ?? ""}`;
  if (err && !state) {
    return <div className="panel center"><p className="error">{err}</p><Link className="button outline" href={orderLink}>Xem đơn hàng</Link></div>;
  }
  if (!state) return <div className="panel center"><p className="muted">Đang kiểm tra kết quả thanh toán…</p></div>;

  if (state.paymentStatus === "PAID") {
    return (
      <div className="panel center done">
        <div className="done-icon" aria-hidden>✓</div>
        <h1>Thanh toán thành công</h1>
        <p>Đơn <strong>{state.orderCode}</strong> đã thanh toán <strong>{formatVnd(state.total)}</strong> qua {METHOD_LABEL[state.method]}.</p>
        <p className="muted">Shop đang chuẩn bị hàng, bạn sẽ nhận thông báo khi đơn được giao.</p>
        <div className="row gap center-row">
          <Link className="button primary" href={orderLink}>Xem đơn hàng</Link>
          <Link className="button outline" href="/">Tiếp tục mua sắm</Link>
        </div>
      </div>
    );
  }
  if (state.status === "CANCELLED") {
    return (
      <div className="panel center">
        <h1>Đơn {state.orderCode} đã hủy</h1>
        <p className="muted">Đơn quá hạn thanh toán hoặc đã bị hủy. Nếu bạn đã chuyển tiền, vui lòng liên hệ shop để được hoàn tiền.</p>
        <Link className="button primary" href="/">Tiếp tục mua sắm</Link>
      </div>
    );
  }

  const b = state.bank;
  if (b) {
    return (
      <div className="panel pay-bank">
        <h1>Chuyển khoản cho đơn {state.orderCode}</h1>
        <p className="muted">Quét mã bằng app ngân hàng bất kỳ. Số tiền và nội dung đã điền sẵn, vui lòng không sửa nội dung chuyển khoản.</p>
        <div className="pay-bank-body">
          <img src={b.qrUrl} alt={`Mã VietQR chuyển ${formatVnd(b.amount)} cho đơn ${state.orderCode}`} width={280} height={330} />
          <dl>
            {b.bankName && <><dt>Ngân hàng</dt><dd>{b.bankName}</dd></>}
            <dt>Số tài khoản</dt><dd><b>{b.accountNo}</b> <button type="button" className="link" onClick={() => copy("stk", b.accountNo)}>{copied === "stk" ? "Đã chép" : "Chép"}</button></dd>
            <dt>Chủ tài khoản</dt><dd>{b.accountName}</dd>
            <dt>Số tiền</dt><dd><span className="big-price">{formatVnd(b.amount)}</span> <button type="button" className="link" onClick={() => copy("tien", String(b.amount))}>{copied === "tien" ? "Đã chép" : "Chép"}</button></dd>
            <dt>Nội dung</dt><dd><b>{b.content}</b> <button type="button" className="link" onClick={() => copy("nd", b.content)}>{copied === "nd" ? "Đã chép" : "Chép"}</button></dd>
          </dl>
        </div>
        <p className="small muted">Shop xác nhận trong giờ làm việc khi tiền về; trang này tự cập nhật. Đơn giữ tối đa 24 giờ.</p>
        <div className="row gap"><Link className="button outline" href={orderLink}>Xem đơn hàng</Link></div>
      </div>
    );
  }

  const others = methods.filter((m) => m.method !== "COD");
  return (
    <div className="panel center">
      {failed ? <>
        <h1>Thanh toán chưa thành công</h1>
        <p className="muted">Giao dịch bị hủy hoặc không hoàn tất, bạn chưa bị trừ tiền. Đơn {state.orderCode} ({formatVnd(state.total)}) vẫn được giữ để bạn thanh toán lại.</p>
      </> : <>
        <h1>Đang chờ xác nhận thanh toán</h1>
        <p className="muted">Chưa nhận được kết quả từ {METHOD_LABEL[state.method]} cho đơn {state.orderCode}. Nếu bạn đã trả tiền, trang sẽ tự cập nhật; nếu chưa, hãy thanh toán lại.</p>
      </>}
      {err && <p className="error">{err}</p>}
      {(pending?.phone || user) && others.length > 0 && (
        <div className="row gap wrap center-row">
          {others.map((m) => (
            <button key={m.method} className={m.method === state.method ? "primary" : "outline"} disabled={busy} onClick={() => retry(m.method)}>
              {m.method === state.method ? `Thanh toán lại bằng ${m.label}` : m.label}
            </button>
          ))}
        </div>
      )}
      <p><Link href={orderLink}>Xem đơn hàng</Link></p>
    </div>
  );
}
