import Icon from "@/components/Icon";
import Link from "@/components/Link";
import { useCallback, useEffect, useRef, useState } from "react";
import { api } from "@/lib/auth";
import { cartChanged, cartId, loadCart, type Quote } from "@/lib/cart";
import { selectedSkus } from "@/lib/cartSelection";
import { track } from "@/lib/track";
import { useAuth } from "@/lib/useAuth";
import { formatVnd, type PublicCoupon } from "@/lib/api";
import { SAVED_COUPON_KEY } from "@/components/AddToCart";
import { imgSize } from "@/lib/img";
import { startPayment, type MethodInfo, type PaymentMethod } from "@/lib/payment";

interface Address { id: number; recipient: string; phone: string; line1: string; ward?: string; district?: string; province: string; isDefault: boolean }
interface OrderView { code: string; total: number; customerPhone: string; paymentMethod: PaymentMethod }

const PAY_ICON: Record<PaymentMethod, string> = { COD: "₫", MOMO: "M", ZALOPAY: "Z", BANK_TRANSFER: "QR", CARD: "▭" };

export default function CheckoutPage() {
  const user = useAuth();
  const [quote, setQuote] = useState<Quote | null>(null);
  const [loadErr, setLoadErr] = useState<string | null>(null);
  const [addresses, setAddresses] = useState<Address[]>([]);
  const [addrId, setAddrId] = useState<number | "new">("new");
  const [form, setForm] = useState({ name: "", phone: "", email: "", line1: "", ward: "", district: "", province: "", note: "" });
  // Mã đã "Lưu" ở trang sản phẩm được điền sẵn
  const [couponInput, setCouponInput] = useState(() => localStorage.getItem(SAVED_COUPON_KEY) ?? "");
  const [coupon, setCoupon] = useState(() => localStorage.getItem(SAVED_COUPON_KEY) ?? "");
  const [coupons, setCoupons] = useState<PublicCoupon[]>([]);
  const [order, setOrder] = useState<OrderView | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [methods, setMethods] = useState<MethodInfo[]>([]);
  const [method, setMethod] = useState<PaymentMethod>("COD");
  // Đơn trả trước đã tạo nhưng chưa mở được cổng (cổng lỗi): cho thử lại / đổi phương thức, không đặt đơn mới
  const [payErr, setPayErr] = useState<string | null>(null);
  // Một key cho mỗi lần mở trang: bấm 2 lần / mạng chập chờn gửi lại vẫn chỉ ra 1 đơn.
  // Đổi nội dung đơn (mã giảm giá, địa chỉ) thì sinh key mới, tránh lỗi "key đã dùng cho đơn khác".
  const idemKey = useRef("");

  const phone = addrId === "new" ? form.phone : addresses.find((a) => a.id === addrId)?.phone ?? "";

  const refreshQuote = useCallback(async () => {
    try {
      const cart = await loadCart();
      if (!cart || cart.items.length === 0) { setLoadErr("Giỏ hàng trống"); return; }
      const skus = selectedSkus(cart);
      if (skus.length === 0) { setLoadErr("Bạn chưa chọn sản phẩm nào trong giỏ hàng"); return; }
      setQuote(await api<Quote>("/orders/quote", { method: "POST", json: { cartId: cart.cartId, selectedSkus: skus, couponCode: coupon || null, customerPhone: phone || null } }));
    } catch (e) { setLoadErr((e as Error).message); }
  }, [coupon, phone]);

  useEffect(() => {
    idemKey.current = crypto.randomUUID();
    fetch("/api/v1/coupons").then((r) => r.json()).then(setCoupons).catch(() => {});
    fetch("/api/v1/payments/methods").then((r) => r.json()).then(setMethods)
      .catch(() => setMethods([{ method: "COD", label: "Thanh toán khi nhận hàng (COD)", description: "" }]));
  }, []);
  useEffect(() => { refreshQuote(); idemKey.current = crypto.randomUUID(); }, [refreshQuote]);
  useEffect(() => { track("BEGIN_CHECKOUT"); }, []); // phễu chuyển đổi ở trang Tổng quan quản trị
  useEffect(() => {
    if (!user) return;
    setForm((f) => ({ ...f, name: f.name || user.fullName, phone: f.phone || user.phone || "", email: f.email || user.email }));
    api<Address[]>("/me/addresses").then((a) => { setAddresses(a); if (a.length) setAddrId(a.find((x) => x.isDefault)?.id ?? a[0].id); }).catch(() => {});
  }, [user]);

  const set = (k: keyof typeof form) => (e: React.ChangeEvent<HTMLInputElement | HTMLTextAreaElement>) => setForm({ ...form, [k]: e.target.value });

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    setBusy(true); setErr(null);
    const a = addrId === "new" ? null : addresses.find((x) => x.id === addrId)!;
    try {
      const o = await api<OrderView>("/orders", {
        method: "POST", headers: { "Idempotency-Key": idemKey.current },
        json: {
          // Đặt đúng các món đang hiện trên trang; món không chọn vẫn ở lại giỏ
          cartId: cartId(), selectedSkus: [...new Set(quote!.items.map((i) => i.sku))], paymentMethod: method, couponCode: quote?.couponCode ?? null, note: form.note || null,
          customerName: a ? a.recipient : form.name, customerPhone: a ? a.phone : form.phone, customerEmail: form.email || null,
          shippingAddress: a ? { line1: a.line1, ward: a.ward ?? null, district: a.district ?? null, province: a.province }
            : { line1: form.line1, ward: form.ward || null, district: form.district || null, province: form.province },
        },
      });
      setOrder(o);
      cartChanged();
      if (quote?.couponCode) localStorage.removeItem(SAVED_COUPON_KEY);
      if (o.paymentMethod !== "COD") await pay(o, o.paymentMethod);
    } catch (e) {
      setErr((e as Error).message);
      idemKey.current = crypto.randomUUID();
      refreshQuote();
    } finally { setBusy(false); }
  }

  async function pay(o: OrderView, m: PaymentMethod) {
    setPayErr(null); setBusy(true);
    try { await startPayment(o.code, o.customerPhone, m); }
    catch (e) { setPayErr((e as Error).message); setBusy(false); }
  }

  if (order && order.paymentMethod !== "COD") {
    const others = methods.filter((m) => m.method !== "COD");
    return (
      <div className="panel center done">
        {payErr ? <>
          <h1>Đã tạo đơn {order.code}</h1>
          <p className="error" role="alert">Chưa mở được trang thanh toán: {payErr}</p>
          <p className="muted">Đơn được giữ {order.paymentMethod === "BANK_TRANSFER" ? "24 giờ" : "30 phút"} để bạn thanh toán. Thử lại hoặc chọn cách khác:</p>
          <div className="row gap wrap center-row">
            {others.map((m) => (
              <button key={m.method} className={m.method === order.paymentMethod ? "primary" : "outline"} disabled={busy}
                onClick={() => pay({ ...order, paymentMethod: m.method }, m.method)}>{m.label}</button>
            ))}
          </div>
        </> : <>
          <h1>Đang chuyển tới trang thanh toán…</h1>
          <p className="muted">Mã đơn {order.code} · {formatVnd(order.total)}</p>
        </>}
      </div>
    );
  }
  if (order) {
    return (
      <div className="panel center done">
        <div className="done-icon" aria-hidden>✓</div>
        <h1>Đặt hàng thành công</h1>
        <p>Mã đơn: <strong>{order.code}</strong> · Thanh toán khi nhận: <strong>{formatVnd(order.total)}</strong></p>
        <p className="muted">Shop sẽ gọi số {order.customerPhone} để xác nhận đơn.</p>
        <div className="row gap">
          {user ? <Link className="button primary" href="/tai-khoan/don-hang">Xem đơn mua</Link>
            : <Link className="button primary" href={`/don-hang?code=${order.code}`}>Tra cứu đơn</Link>}
          <Link className="button outline" href="/">Tiếp tục mua sắm</Link>
        </div>
      </div>
    );
  }
  if (loadErr) return <div className="panel center"><p>{loadErr}</p><Link href="/gio-hang">Xem giỏ hàng</Link></div>;
  if (!quote) return <p className="muted">Đang tải…</p>;
  if (quote.items.length === 0) return <div className="panel center"><p>Giỏ hàng trống.</p><Link href="/">Xem sản phẩm</Link></div>;

  // Một SKU có thể tách 2 dòng (giá deal + giá thường) nên so tồn kho theo tổng số lượng của SKU
  const short = (sku: string) => {
    const lines = quote.items.filter((i) => i.sku === sku);
    return lines.reduce((s, i) => s + i.qty, 0) > lines[0].available;
  };

  return (
    <form className="checkout" onSubmit={submit}>
      <section className="panel address-panel">
        <h2>📍 Địa chỉ nhận hàng</h2>
        {user === null && <p className="small muted"><Link href="/dang-nhap?next=/thanh-toan">Đăng nhập</Link> để dùng sổ địa chỉ và theo dõi đơn.</p>}
        {addresses.length > 0 && (
          <div className="addr-list">
            {addresses.map((a) => (
              <label key={a.id} className={addrId === a.id ? "addr selected" : "addr"}>
                <input type="radio" name="addr" checked={addrId === a.id} onChange={() => setAddrId(a.id)} />
                <span><b>{a.recipient}</b> ({a.phone}){a.isDefault && <em className="tag">Mặc định</em>}<br />
                  <span className="small muted">{[a.line1, a.ward, a.district, a.province].filter(Boolean).join(", ")}</span></span>
              </label>
            ))}
            <label className={addrId === "new" ? "addr selected" : "addr"}>
              <input type="radio" name="addr" checked={addrId === "new"} onChange={() => setAddrId("new")} /> Giao tới địa chỉ khác
            </label>
          </div>
        )}
        {addrId === "new" && (
          <div className="form-grid">
            <label>Họ tên *<input value={form.name} onChange={set("name")} required maxLength={120} autoComplete="name" /></label>
            <label>Số điện thoại *<input value={form.phone} onChange={set("phone")} required pattern="^(0|\+84)[0-9]{9}$" autoComplete="tel" title="VD: 0912345678" /></label>
            <label className="span2">Địa chỉ *<input value={form.line1} onChange={set("line1")} required maxLength={255} placeholder="Số nhà, đường" autoComplete="street-address" /></label>
            <label>Phường/Xã<input value={form.ward} onChange={set("ward")} /></label>
            <label>Quận/Huyện<input value={form.district} onChange={set("district")} /></label>
            <label>Tỉnh/Thành phố *<input value={form.province} onChange={set("province")} required /></label>
            <label>Email<input type="email" value={form.email} onChange={set("email")} autoComplete="email" /></label>
          </div>
        )}
      </section>

      <section className="panel">
        <h2>Sản phẩm</h2>
        {quote.items.map((i) => (
          <div key={`${i.sku}-${i.unitPrice}`} className="co-row">
            <span className="thumb tiny">{i.imageUrl ? <img src={imgSize(i.imageUrl, 160)} alt="" width={60} height={60} /> : <span className="placeholder">{i.name.slice(0, 1)}</span>}</span>
            <span className="grow">{i.name}{i.flashSale && <span className="flash-tag inline"><Icon name="bolt" label="Flash sale" /></span>}{i.dealName && <span className="deal-tag block">{i.dealName}</span>}
              {short(i.sku) && <span className="error small block">Chỉ còn {i.available}</span>}</span>
            <span>{i.listPrice > i.unitPrice && <s className="muted small">{formatVnd(i.listPrice)} </s>}{formatVnd(i.unitPrice)}</span>
            <span>× {i.qty}</span>
            <span className="price">{formatVnd(i.lineTotal)}</span>
          </div>
        ))}
        <label className="note">Lời nhắn cho shop<textarea value={form.note} onChange={set("note")} maxLength={500} placeholder="VD: gọi trước khi giao" /></label>
      </section>

      <section className="panel">
        <h2>🎟 Mã giảm giá</h2>
        <div className="row gap">
          <input value={couponInput} onChange={(e) => setCouponInput(e.target.value.toUpperCase())} placeholder="Nhập mã" aria-label="Mã giảm giá" />
          <button type="button" className="outline" onClick={() => setCoupon(couponInput.trim())} disabled={!couponInput.trim()}>Áp dụng</button>
          {quote.couponCode && <button type="button" className="link" onClick={() => { setCoupon(""); setCouponInput(""); }}>Bỏ mã</button>}
        </div>
        {quote.couponError && <p className="error small">{quote.couponError}</p>}
        {quote.couponCode && <p className="ok small">Đã áp dụng {quote.couponCode}: −{formatVnd(quote.discount)}</p>}
        {coupons.length > 0 && (
          <div className="coupon-pick">
            {coupons.map((c) => (
              <button type="button" key={c.code} className={quote.couponCode === c.code ? "chip selected" : "chip"}
                onClick={() => { setCouponInput(c.code); setCoupon(c.code); }} disabled={quote.subtotal < c.minSubtotal}
                title={quote.subtotal < c.minSubtotal ? `Đơn tối thiểu ${formatVnd(c.minSubtotal)}` : c.description}>
                {c.code} · {c.type === "PERCENT" ? `-${c.value}%` : `-${formatVnd(c.value)}`}
              </button>
            ))}
          </div>
        )}
      </section>

      <section className="panel">
        <h2>Phương thức thanh toán</h2>
        <div className="addr-list pay-methods" role="radiogroup" aria-label="Phương thức thanh toán">
          {methods.map((m) => (
            <label key={m.method} className={method === m.method ? "addr selected" : "addr"}>
              <input type="radio" name="pay" checked={method === m.method} onChange={() => setMethod(m.method)} />
              <span className={`pay-logo pay-${m.method.toLowerCase()}`} aria-hidden>{PAY_ICON[m.method]}</span>
              <span><b>{m.label}</b><br /><span className="small muted">{m.description}</span></span>
            </label>
          ))}
        </div>
        {method !== "COD" && <p className="small muted">Bạn sẽ được chuyển sang trang thanh toán ngay sau khi đặt. Đơn chưa thanh toán sẽ tự hủy sau {method === "BANK_TRANSFER" ? "24 giờ" : "30 phút"}.</p>}
      </section>

      <section className="panel summary">
        <h2>{methods.find((m) => m.method === method)?.label ?? "Thanh toán khi nhận hàng (COD)"}</h2>
        <dl>
          <dt>Tổng tiền hàng</dt><dd>{formatVnd(quote.subtotal)}</dd>
          <dt>Phí vận chuyển</dt><dd>{quote.shippingFee === 0 ? "Miễn phí" : formatVnd(quote.shippingFee)}</dd>
          {quote.discount > 0 && <><dt>Giảm giá</dt><dd className="accent">−{formatVnd(quote.discount)}</dd></>}
          <dt className="total">Tổng thanh toán</dt><dd className="total big-price">{formatVnd(quote.total)}</dd>
        </dl>
        {quote.shippingFee > 0 && <p className="small muted">Mua thêm {formatVnd(quote.freeShippingThreshold - quote.subtotal)} để được miễn phí giao hàng.</p>}
        {err && <p className="error" role="alert">{err}</p>}
        <button className="primary big" disabled={busy || quote.items.some((i) => short(i.sku))}>{busy ? "Đang đặt…" : method === "COD" ? "Đặt hàng" : "Đặt hàng và thanh toán"}</button>
      </section>
    </form>
  );
}
