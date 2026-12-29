import { useEffect, useState } from "react";
import { api } from "@/lib/auth";
import { Alerts } from "@/components/admin/ui";
import { formatVnd, type Deal } from "@/lib/api";

const empty = { name: "", type: "ADD_ON" as Deal["type"], skus: "", maxPerMain: 1, minQty: 2, percent: 10, startsAt: "", endsAt: "", addOns: [{ sku: "", dealPrice: "" }] };
const toIso = (v: string) => (v ? new Date(v).toISOString() : null);
const fmt = (s?: string) => (s ? new Date(s).toLocaleString("vi-VN") : "không hạn");
const split = (s: string) => s.split(/[\s,;]+/).filter(Boolean).map((x) => x.toUpperCase());
const ROLE = { MAIN: "Sản phẩm chính", ADD_ON: "Mua kèm", COMBO: "Combo" } as const;

/** Quản trị deal mua kèm và combo (trang Khuyến mãi). */
export default function DealsPanel() {
  const [deals, setDeals] = useState<Deal[]>([]);
  const [f, setF] = useState(empty);
  const [msg, setMsg] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const load = () => { api<Deal[]>("/admin/deals").then(setDeals).catch((e) => setErr(e.message)); };
  useEffect(load, []);

  const run = async (fn: () => Promise<unknown>, ok: string) => {
    setErr(null); setMsg(null);
    try { await fn(); setMsg(ok); load(); return true; } catch (e) { setErr((e as Error).message); return false; }
  };
  const setAddOn = (k: number, v: Partial<(typeof f.addOns)[number]>) => setF({ ...f, addOns: f.addOns.map((x, i) => i === k ? { ...x, ...v } : x) });

  async function create(e: React.FormEvent) {
    e.preventDefault();
    const common = { name: f.name, type: f.type, startsAt: toIso(f.startsAt), endsAt: toIso(f.endsAt) };
    const json = f.type === "COMBO"
      ? { ...common, minQty: Number(f.minQty), percent: Number(f.percent), items: split(f.skus).map((sku) => ({ sku, role: "COMBO" })) }
      : { ...common, maxPerMain: Number(f.maxPerMain), items: [...split(f.skus).map((sku) => ({ sku, role: "MAIN" })),
          ...f.addOns.filter((i) => i.sku.trim()).map((i) => ({ sku: i.sku, role: "ADD_ON", dealPrice: Number(i.dealPrice) }))] };
    if (await run(() => api("/admin/deals", { method: "POST", json }), "Đã tạo deal")) setF(empty);
  }

  return (
    <section className="panel">
      <div className="card-title"><span>Mua kèm và combo ({deals.length})</span></div>
      <Alerts err={err} msg={msg} />
      {deals.map((d) => (
        <div key={d.id} className="flash-admin">
          <div className="row between">
            <div><b>{d.name}</b> <span className="small muted">{d.type === "COMBO" ? `Mua ${d.minQty} giảm ${d.percent}%` : `Mua kèm, tối đa ${d.maxPerMain} suất / sản phẩm chính`} · {fmt(d.startsAt)} → {fmt(d.endsAt)}</span></div>
            <div className="row gap">
              <span className={`badge ${d.active ? "badge-ok" : "badge-off"}`}>{d.active ? "Đang bật" : "Tắt"}</span>
              <button className="outline btn-sm" onClick={() => run(() => api(`/admin/deals/${d.id}`, { method: "PATCH", json: { active: !d.active } }), "Đã cập nhật deal")}>{d.active ? "Tắt" : "Bật"}</button>
            </div>
          </div>
          <div className="table-wrap" style={{ marginTop: 12 }}><table className="table">
            <thead><tr><th>SKU</th><th>Sản phẩm</th><th>Vai trò</th><th className="num">Giá thường</th><th className="num">Giá deal</th></tr></thead>
            <tbody>{d.items.map((i) => (
              <tr key={i.sku}><td className="mono">{i.sku}</td><td>{i.productName} {i.volumeMl}ml</td><td>{ROLE[i.role]}</td><td className="num">{formatVnd(i.price)}</td>
                <td className="num price">{i.role === "COMBO" ? `−${d.percent}%` : formatVnd(i.dealPrice)}</td></tr>
            ))}</tbody>
          </table></div>
        </div>
      ))}
      <form className="form-grid" style={{ marginTop: 16, paddingTop: 16, borderTop: "1px solid var(--line)" }} onSubmit={create}>
        <h3 className="span-all" style={{ margin: 0 }}>Tạo deal</h3>
        <label>Loại deal<select value={f.type} onChange={(e) => setF({ ...f, type: e.target.value as Deal["type"] })}><option value="ADD_ON">Mua kèm deal sốc</option><option value="COMBO">Combo mua nhiều giảm %</option></select></label>
        <label>Tên deal<input value={f.name} onChange={(e) => setF({ ...f, name: e.target.value })} required maxLength={120} /></label>
        <label>{f.type === "COMBO" ? "SKU trong combo" : "SKU sản phẩm chính"}<input value={f.skus} onChange={(e) => setF({ ...f, skus: e.target.value })} required placeholder="Nhiều SKU cách nhau bằng dấu phẩy" /></label>
        {f.type === "COMBO" ? <>
          <label>Mua từ (sản phẩm)<input type="number" min={2} max={10} value={f.minQty} onChange={(e) => setF({ ...f, minQty: Number(e.target.value) })} required /></label>
          <label>Giảm (%)<input type="number" min={1} max={90} value={f.percent} onChange={(e) => setF({ ...f, percent: Number(e.target.value) })} required /></label>
        </> : <label>Suất giá sốc / sản phẩm chính<input type="number" min={1} max={10} value={f.maxPerMain} onChange={(e) => setF({ ...f, maxPerMain: Number(e.target.value) })} required /></label>}
        <label>Deal bắt đầu<input type="datetime-local" value={f.startsAt} onChange={(e) => setF({ ...f, startsAt: e.target.value })} /></label>
        <label>Deal kết thúc<input type="datetime-local" value={f.endsAt} onChange={(e) => setF({ ...f, endsAt: e.target.value })} /></label>
        {f.type === "ADD_ON" && (
          <div className="span-all">
            {f.addOns.map((it, k) => (
              <div key={k} className="row gap" style={{ marginBottom: 8 }}>
                <input placeholder="SKU mua kèm" value={it.sku} onChange={(e) => setAddOn(k, { sku: e.target.value.toUpperCase() })} required={k === 0} />
                <label className="inline">Giá mua kèm<input type="number" min={0} className="w-md" value={it.dealPrice} onChange={(e) => setAddOn(k, { dealPrice: e.target.value })} required={k === 0 || !!it.sku} /></label>
                {f.addOns.length > 1 && <button type="button" className="link danger" onClick={() => setF({ ...f, addOns: f.addOns.filter((_, i) => i !== k) })}>Xóa</button>}
              </div>
            ))}
            <button type="button" className="outline" onClick={() => setF({ ...f, addOns: [...f.addOns, { sku: "", dealPrice: "" }] })}>+ Sản phẩm kèm</button>
          </div>
        )}
        <div className="span-all form-actions" style={{ marginTop: 0 }}><button className="primary">Tạo deal</button></div>
      </form>
    </section>
  );
}
