"use client";
import { useEffect, useState } from "react";
import { api } from "@/lib/auth";
import { Alerts, Card, EmptyState, PageHeader } from "@/components/admin/ui";

interface Banner { id: number; title: string; subtitle?: string; imageUrl?: string; linkUrl?: string; bgColor?: string; sortOrder: number; active: boolean }
type Form = Omit<Banner, "id">;
const empty: Form = { title: "", subtitle: "", imageUrl: "", linkUrl: "", bgColor: "#4b3d31", sortOrder: 0, active: true };

export default function Banners() {
  const [list, setList] = useState<Banner[]>([]);
  const [form, setForm] = useState<Form>(empty);
  const [editId, setEditId] = useState<number | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const load = () => api<Banner[]>("/admin/banners").then(setList).catch((e) => setErr(e.message));
  useEffect(() => { load(); }, []);

  const clean = (x: Form) => ({ ...x, subtitle: x.subtitle || null, imageUrl: x.imageUrl || null, linkUrl: x.linkUrl || null, bgColor: x.bgColor || null });

  async function save(e: React.FormEvent) {
    e.preventDefault(); setErr(null);
    try {
      if (editId) await api(`/admin/banners/${editId}`, { method: "PUT", json: clean(form) });
      else await api("/admin/banners", { method: "POST", json: clean(form) });
      setForm(empty); setEditId(null); load();
    } catch (e) { setErr((e as Error).message); }
  }
  async function remove(id: number) {
    if (!confirm("Xóa banner này?")) return;
    try { await api(`/admin/banners/${id}`, { method: "DELETE" }); load(); } catch (e) { setErr((e as Error).message); }
  }

  return (
    <div>
      <PageHeader title="Banner trang chủ" description="Banner chạy tự động ở đầu trang chủ, sắp theo thứ tự tăng dần." />
      <Alerts err={err} />
      <div className="split">
        <Card title={`Danh sách (${list.length})`} flush>
          {list.length === 0 ? <EmptyState title="Chưa có banner" /> : (
            <div className="table-wrap"><table className="table">
              <thead><tr><th>Xem trước</th><th>Tiêu đề</th><th className="num">Thứ tự</th><th>Trạng thái</th><th className="col-actions">Thao tác</th></tr></thead>
              <tbody>{list.map((b) => (
                <tr key={b.id} className={editId === b.id ? "is-editing" : ""}>
                  <td><div className="banner-thumb" style={{ background: b.bgColor ?? "#4b3d31" }}>{b.title}</div></td>
                  <td><b>{b.title}</b>{b.subtitle && <span className="sub">{b.subtitle}</span>}{b.linkUrl && <span className="sub mono">{b.linkUrl}</span>}</td>
                  <td className="num">{b.sortOrder}</td>
                  <td><span className={`badge ${b.active ? "badge-ok" : "badge-off"}`}>{b.active ? "Đang hiện" : "Ẩn"}</span></td>
                  <td className="col-actions"><div>
                    <button className="outline btn-sm" onClick={() => { setEditId(b.id); setForm({ title: b.title, subtitle: b.subtitle ?? "", imageUrl: b.imageUrl ?? "", linkUrl: b.linkUrl ?? "", bgColor: b.bgColor ?? "#4b3d31", sortOrder: b.sortOrder, active: b.active }); }}>Sửa</button>
                    <button className="outline danger btn-sm" onClick={() => remove(b.id)}>Xóa</button>
                  </div></td>
                </tr>
              ))}</tbody>
            </table></div>
          )}
        </Card>
        <form className="panel" onSubmit={save}>
          <div className="card-title"><span>{editId ? `Sửa banner #${editId}` : "Thêm banner"}</span></div>
          <div className="form-grid" style={{ gridTemplateColumns: "1fr 1fr" }}>
            <label className="span-all">Tiêu đề *<input value={form.title} onChange={(e) => setForm({ ...form, title: e.target.value })} required maxLength={120} /></label>
            <label className="span-all">Dòng phụ<input value={form.subtitle} onChange={(e) => setForm({ ...form, subtitle: e.target.value })} maxLength={200} /></label>
            <label className="span-all">Ảnh (URL)<input value={form.imageUrl} onChange={(e) => setForm({ ...form, imageUrl: e.target.value })} placeholder="https://…" /></label>
            <label className="span-all">Liên kết<input value={form.linkUrl} onChange={(e) => setForm({ ...form, linkUrl: e.target.value })} placeholder="/tim-kiem?flashSale=true" /></label>
            <label>Màu nền<input type="color" value={form.bgColor} onChange={(e) => setForm({ ...form, bgColor: e.target.value })} /></label>
            <label>Thứ tự<input type="number" value={form.sortOrder} onChange={(e) => setForm({ ...form, sortOrder: Number(e.target.value) })} /></label>
            <label className="inline span-all"><input type="checkbox" checked={form.active} onChange={(e) => setForm({ ...form, active: e.target.checked })} /> Hiển thị trên trang chủ</label>
          </div>
          <div className="form-actions">
            <button className="primary">{editId ? "Lưu thay đổi" : "Thêm banner"}</button>
            {editId && <button type="button" onClick={() => { setEditId(null); setForm(empty); }}>Hủy</button>}
          </div>
        </form>
      </div>
    </div>
  );
}
