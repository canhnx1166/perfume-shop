"use client";
import { useEffect, useState } from "react";
import { api } from "@/lib/auth";
import { Alerts, Card, EmptyState, PageHeader } from "@/components/admin/ui";

interface Low { sku: string; productName: string; volumeMl: number; stockQty: number; reservedQty: number; threshold: number }

export default function Inventory() {
  const [low, setLow] = useState<Low[]>([]);
  const [lines, setLines] = useState([{ sku: "", qty: 1, unitCost: 0 }]);
  const [note, setNote] = useState("");
  const [adj, setAdj] = useState({ sku: "", qtyChange: 0, note: "" });
  const [msg, setMsg] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const load = () => api<Low[]>("/admin/inventory/low-stock").then(setLow).catch(() => {});
  useEffect(() => { load(); }, []);

  async function doImport(e: React.FormEvent) {
    e.preventDefault(); setErr(null); setMsg(null);
    try {
      const r = await api<{ ref: string }>("/admin/inventory/imports", { method: "POST", json: { items: lines.filter((l) => l.sku), note } });
      setMsg(`Đã nhập kho, mã phiếu ${r.ref}`); setLines([{ sku: "", qty: 1, unitCost: 0 }]); setNote(""); load();
    } catch (e) { setErr((e as Error).message); }
  }
  async function doAdjust(e: React.FormEvent) {
    e.preventDefault(); setErr(null); setMsg(null);
    try { await api("/admin/inventory/adjustments", { method: "POST", json: adj }); setMsg("Đã điều chỉnh tồn kho"); setAdj({ sku: "", qtyChange: 0, note: "" }); load(); }
    catch (e) { setErr((e as Error).message); }
  }

  return (
    <div>
      <PageHeader title="Kho hàng" description="Nhập hàng theo phiếu (giá vốn bình quân gia quyền), điều chỉnh kiểm kê và theo dõi hàng sắp hết." />
      <Alerts err={err} msg={msg} />
      <div className="split">
        <form className="panel" onSubmit={doImport}>
          <div className="card-title"><span>Phiếu nhập hàng</span></div>
          <div className="repeat-head import-grid"><span>SKU</span><span>Số lượng</span><span>Đơn giá nhập (₫)</span><span /></div>
          {lines.map((l, i) => (
            <div key={i} className="repeat-row import-grid">
              <input placeholder="VD: DIOR-SAUVAGE-EDP-10" aria-label="SKU" value={l.sku} onChange={(e) => setLines(lines.map((x, k) => k === i ? { ...x, sku: e.target.value.toUpperCase() } : x))} required={i === 0} />
              <input type="number" min={1} aria-label="Số lượng" value={l.qty} onChange={(e) => setLines(lines.map((x, k) => k === i ? { ...x, qty: Number(e.target.value) } : x))} />
              <input type="number" min={0} aria-label="Đơn giá nhập" value={l.unitCost} onChange={(e) => setLines(lines.map((x, k) => k === i ? { ...x, unitCost: Number(e.target.value) } : x))} />
              {lines.length > 1 ? <button type="button" className="icon-btn" aria-label="Xóa dòng" onClick={() => setLines(lines.filter((_, k) => k !== i))}>×</button> : <span />}
            </div>
          ))}
          <button type="button" className="link" style={{ marginTop: 8 }} onClick={() => setLines([...lines, { sku: "", qty: 1, unitCost: 0 }])}>+ Thêm dòng</button>
          <label style={{ marginTop: 16 }}>Ghi chú<input placeholder="Nhà cung cấp, số hóa đơn…" value={note} onChange={(e) => setNote(e.target.value)} /></label>
          <p className="hint">Lưu hóa đơn nhập để chứng minh nguồn gốc hàng.</p>
          <div className="form-actions"><button className="primary">Nhập kho</button></div>
        </form>
        <form className="panel" onSubmit={doAdjust}>
          <div className="card-title"><span>Điều chỉnh kiểm kê</span></div>
          <div className="form-grid" style={{ gridTemplateColumns: "1fr" }}>
            <label>SKU *<input value={adj.sku} onChange={(e) => setAdj({ ...adj, sku: e.target.value.toUpperCase() })} required /></label>
            <label>Thay đổi (+ thêm / − bớt)<input type="number" value={adj.qtyChange} onChange={(e) => setAdj({ ...adj, qtyChange: Number(e.target.value) })} /></label>
            <label>Lý do *<input value={adj.note} onChange={(e) => setAdj({ ...adj, note: e.target.value })} required placeholder="VD: vỡ chai, kiểm kê cuối tháng" /></label>
          </div>
          <div className="form-actions"><button className="outline">Điều chỉnh</button></div>
        </form>
      </div>
      <Card title={`Sắp hết hàng (${low.length})`} flush>
        {low.length === 0 ? <EmptyState title="Không có biến thể nào sắp hết" /> : (
          <div className="table-wrap"><table className="table">
            <thead><tr><th>SKU</th><th>Sản phẩm</th><th className="num">Tồn</th><th className="num">Đang giữ</th><th className="num">Ngưỡng</th></tr></thead>
            <tbody>{low.map((l) => (
              <tr key={l.sku}><td className="mono">{l.sku}</td><td>{l.productName} {l.volumeMl}ml</td><td className={`num ${l.stockQty === 0 ? "low" : ""}`}>{l.stockQty}</td><td className="num">{l.reservedQty}</td><td className="num">{l.threshold}</td></tr>
            ))}</tbody>
          </table></div>
        )}
      </Card>
    </div>
  );
}
