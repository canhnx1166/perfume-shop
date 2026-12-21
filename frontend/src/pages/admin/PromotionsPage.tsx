import { useEffect, useState } from "react";
import { api } from "@/lib/auth";
import DealsPanel from "@/components/admin/DealsPanel";
import { Alerts, PageHeader } from "@/components/admin/ui";
import { formatVnd } from "@/lib/api";

interface Coupon {
  id: number; code: string; description?: string; type: "PERCENT" | "FIXED"; value: number; minSubtotal: number;
  maxDiscount?: number; startsAt?: string; endsAt?: string; usageLimit?: number; usedCount: number; oncePerCustomer: boolean; active: boolean;
}
interface FlashItem { sku: string; productName: string; volumeMl: number; price: number; salePrice: number; quota: number; soldQty: number }
interface Flash { id: number; name: string; startsAt: string; endsAt: string; active: boolean; items: FlashItem[] }

const emptyCoupon = { code: "", description: "", type: "PERCENT" as "PERCENT" | "FIXED", value: 10, minSubtotal: 0, maxDiscount: "", usageLimit: "", startsAt: "", endsAt: "", oncePerCustomer: true };
const toIso = (v: string) => (v ? new Date(v).toISOString() : null);
const fmt = (s?: string) => (s ? new Date(s).toLocaleString("vi-VN") : "—");

export default function Promotions() {
  const [coupons, setCoupons] = useState<Coupon[]>([]);
  const [flash, setFlash] = useState<Flash[]>([]);
  const [c, setC] = useState(emptyCoupon);
  const [f, setF] = useState({ name: "", startsAt: "", endsAt: "", items: [{ sku: "", salePrice: 0, quota: 10 }] });
  const [msg, setMsg] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);

  const load = () => {
    api<Coupon[]>("/admin/coupons").then(setCoupons).catch((e) => setErr(e.message));
    api<Flash[]>("/admin/flash-sales").then(setFlash).catch(() => {});
  };
  useEffect(load, []);

  const run = async (fn: () => Promise<unknown>, ok: string) => {
    setErr(null); setMsg(null);
    try { await fn(); setMsg(ok); load(); return true; } catch (e) { setErr((e as Error).message); return false; }
  };

  function couponBody(x: Coupon) {
    return { code: x.code, description: x.description, type: x.type, value: x.value, minSubtotal: x.minSubtotal, maxDiscount: x.maxDiscount ?? null,
      startsAt: x.startsAt ?? null, endsAt: x.endsAt ?? null, usageLimit: x.usageLimit ?? null, oncePerCustomer: x.oncePerCustomer, active: x.active };
  }

  async function createCoupon(e: React.FormEvent) {
    e.preventDefault();
    const ok = await run(() => api("/admin/coupons", { method: "POST", json: {
      code: c.code.toUpperCase(), description: c.description || null, type: c.type, value: Number(c.value), minSubtotal: Number(c.minSubtotal),
      maxDiscount: c.maxDiscount ? Number(c.maxDiscount) : null, usageLimit: c.usageLimit ? Number(c.usageLimit) : null,
      startsAt: toIso(c.startsAt), endsAt: toIso(c.endsAt), oncePerCustomer: c.oncePerCustomer, active: true } }), "Đã tạo mã giảm giá");
    if (ok) setC(emptyCoupon);
  }

  async function createFlash(e: React.FormEvent) {
    e.preventDefault();
    const ok = await run(() => api("/admin/flash-sales", { method: "POST", json: {
      name: f.name, startsAt: toIso(f.startsAt), endsAt: toIso(f.endsAt),
      items: f.items.filter((i) => i.sku).map((i) => ({ sku: i.sku, salePrice: Number(i.salePrice), quota: Number(i.quota) })) } }), "Đã tạo flash sale");
    if (ok) setF({ name: "", startsAt: "", endsAt: "", items: [{ sku: "", salePrice: 0, quota: 10 }] });
  }

  return (
    <div>
      <PageHeader title="Khuyến mãi" description="Mã giảm giá áp dụng khi thanh toán, deal mua kèm, combo và chương trình flash sale theo khung giờ." />
      <Alerts err={err} msg={msg} />

      <section className="panel">
        <div className="card-title"><span>Mã giảm giá ({coupons.length})</span></div>
        <div className="table-wrap"><table className="table">
          <thead><tr><th>Mã</th><th>Giảm</th><th className="num">Đơn tối thiểu</th><th>Hiệu lực</th><th className="num">Đã dùng</th><th>Trạng thái</th><th className="col-actions">Thao tác</th></tr></thead>
          <tbody>{coupons.map((x) => (
            <tr key={x.id}>
              <td><b className="mono">{x.code}</b><div className="small muted">{x.description}</div></td>
              <td>{x.type === "PERCENT" ? `${x.value}%` : formatVnd(x.value)}{x.maxDiscount ? <div className="small muted">tối đa {formatVnd(x.maxDiscount)}</div> : null}</td>
              <td className="num">{formatVnd(x.minSubtotal)}</td>
              <td className="small">{fmt(x.startsAt)} → {fmt(x.endsAt)}</td>
              <td className="num">{x.usedCount}{x.usageLimit ? ` / ${x.usageLimit}` : ""}{x.oncePerCustomer && <div className="small muted">1 lần/khách</div>}</td>
              <td><span className={`badge ${x.active ? "badge-ok" : "badge-off"}`}>{x.active ? "Đang bật" : "Tắt"}</span></td>
              <td className="col-actions"><button className="outline btn-sm" onClick={() => run(() => api(`/admin/coupons/${x.id}`, { method: "PUT", json: { ...couponBody(x), active: !x.active } }), x.active ? "Đã tắt mã" : "Đã bật mã")}>{x.active ? "Tắt" : "Bật"}</button></td>
            </tr>
          ))}</tbody>
        </table></div>
        <form className="form-grid" style={{ marginTop: 16, paddingTop: 16, borderTop: "1px solid var(--line)" }} onSubmit={createCoupon}>
          <h3 className="span-all" style={{ margin: 0 }}>Tạo mã mới</h3>
          <label>Mã<input value={c.code} onChange={(e) => setC({ ...c, code: e.target.value })} pattern="[A-Za-z0-9_\-]+" required /></label>
          <label>Mô tả<input value={c.description} onChange={(e) => setC({ ...c, description: e.target.value })} /></label>
          <label>Loại<select value={c.type} onChange={(e) => setC({ ...c, type: e.target.value as "PERCENT" | "FIXED" })}><option value="PERCENT">Phần trăm</option><option value="FIXED">Số tiền</option></select></label>
          <label>Giá trị {c.type === "PERCENT" ? "(%)" : "(₫)"}<input type="number" min={1} max={c.type === "PERCENT" ? 100 : undefined} value={c.value} onChange={(e) => setC({ ...c, value: Number(e.target.value) })} required /></label>
          <label>Đơn tối thiểu (₫)<input type="number" min={0} value={c.minSubtotal} onChange={(e) => setC({ ...c, minSubtotal: Number(e.target.value) })} /></label>
          <label>Giảm tối đa (₫)<input type="number" min={1} value={c.maxDiscount} onChange={(e) => setC({ ...c, maxDiscount: e.target.value })} placeholder="Không giới hạn" /></label>
          <label>Tổng lượt dùng<input type="number" min={1} value={c.usageLimit} onChange={(e) => setC({ ...c, usageLimit: e.target.value })} placeholder="Không giới hạn" /></label>
          <label>Bắt đầu<input type="datetime-local" value={c.startsAt} onChange={(e) => setC({ ...c, startsAt: e.target.value })} /></label>
          <label>Kết thúc<input type="datetime-local" value={c.endsAt} onChange={(e) => setC({ ...c, endsAt: e.target.value })} /></label>
          <label className="inline"><input type="checkbox" checked={c.oncePerCustomer} onChange={(e) => setC({ ...c, oncePerCustomer: e.target.checked })} /> Mỗi khách (SĐT) dùng 1 lần</label>
          <div className="span-all form-actions" style={{ marginTop: 0 }}><button className="primary">Tạo mã</button></div>
        </form>
      </section>

      <DealsPanel />

      <section className="panel">
        <div className="card-title"><span>Flash sale ({flash.length})</span></div>
        {flash.map((s) => (
          <div key={s.id} className="flash-admin">
            <div className="row between">
              <div><b>{s.name}</b> <span className="small muted">{fmt(s.startsAt)} → {fmt(s.endsAt)}</span></div>
              <div className="row gap">
                <span className={`badge ${s.active ? "badge-ok" : "badge-off"}`}>{s.active ? "Đang bật" : "Tắt"}</span>
                <button className="outline btn-sm" onClick={() => run(() => api(`/admin/flash-sales/${s.id}`, { method: "PATCH", json: { active: !s.active } }), "Đã cập nhật flash sale")}>{s.active ? "Tắt" : "Bật"}</button>
              </div>
            </div>
            <div className="table-wrap" style={{ marginTop: 12 }}><table className="table">
              <thead><tr><th>SKU</th><th>Sản phẩm</th><th className="num">Giá gốc</th><th className="num">Giá sale</th><th className="num">Đã bán / suất</th></tr></thead>
              <tbody>{s.items.map((i) => (
                <tr key={i.sku}><td className="mono">{i.sku}</td><td>{i.productName} {i.volumeMl}ml</td><td className="num">{formatVnd(i.price)}</td><td className="num price">{formatVnd(i.salePrice)}</td><td className="num">{i.soldQty} / {i.quota}</td></tr>
              ))}</tbody>
            </table></div>
          </div>
        ))}
        <form onSubmit={createFlash} style={{ marginTop: 16, paddingTop: 16, borderTop: "1px solid var(--line)" }}>
          <h3 style={{ marginTop: 0 }}>Tạo flash sale</h3>
          <div className="row gap wrap" style={{ marginBottom: 8 }}>
            <input className="grow" placeholder="Tên chương trình" value={f.name} onChange={(e) => setF({ ...f, name: e.target.value })} required />
            <label className="inline">Từ<input type="datetime-local" value={f.startsAt} onChange={(e) => setF({ ...f, startsAt: e.target.value })} required /></label>
            <label className="inline">Đến<input type="datetime-local" value={f.endsAt} onChange={(e) => setF({ ...f, endsAt: e.target.value })} required /></label>
          </div>
          {f.items.map((it, i) => (
            <div key={i} className="row gap" style={{ marginBottom: 8 }}>
              <input placeholder="SKU" value={it.sku} onChange={(e) => setF({ ...f, items: f.items.map((x, k) => k === i ? { ...x, sku: e.target.value.toUpperCase() } : x) })} required={i === 0} />
              <label className="inline">Giá sale<input type="number" min={0} className="w-md" value={it.salePrice} onChange={(e) => setF({ ...f, items: f.items.map((x, k) => k === i ? { ...x, salePrice: Number(e.target.value) } : x) })} /></label>
              <label className="inline">Suất<input type="number" min={1} className="w-sm" value={it.quota} onChange={(e) => setF({ ...f, items: f.items.map((x, k) => k === i ? { ...x, quota: Number(e.target.value) } : x) })} /></label>
              {f.items.length > 1 && <button type="button" className="link danger" onClick={() => setF({ ...f, items: f.items.filter((_, k) => k !== i) })}>Xóa</button>}
            </div>
          ))}
          <div className="row gap">
            <button type="button" className="outline" onClick={() => setF({ ...f, items: [...f.items, { sku: "", salePrice: 0, quota: 10 }] })}>+ Sản phẩm</button>
            <button className="primary">Tạo flash sale</button>
          </div>
        </form>
      </section>
    </div>
  );
}
