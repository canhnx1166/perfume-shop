"use client";
import { useEffect, useState } from "react";
import { api } from "@/lib/auth";
import type { Brand } from "@/lib/api";
import { uploadImage } from "@/lib/upload";
import Icon from "@/components/Icon";
import { Alerts, Card, EmptyState, Loading, PageHeader } from "@/components/admin/ui";

type Form = { name: string; slug: string; country: string; logoUrl: string };
const empty: Form = { name: "", slug: "", country: "", logoUrl: "" };

export default function Brands() {
  const [list, setList] = useState<Brand[]>([]);
  const [form, setForm] = useState<Form>(empty);
  const [editId, setEditId] = useState<number | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [msg, setMsg] = useState<string | null>(null);
  const [uploading, setUploading] = useState(false);
  const [loading, setLoading] = useState(true);
  const load = () => fetch("/api/v1/brands", { cache: "no-store" }).then((r) => r.json()).then(setList).catch((e) => setErr(e.message)).finally(() => setLoading(false));
  useEffect(() => { load(); }, []);

  const reset = () => { setForm(empty); setEditId(null); };

  async function save(e: React.FormEvent) {
    e.preventDefault(); setErr(null); setMsg(null);
    const body = { name: form.name.trim(), slug: form.slug.trim() || null, country: form.country.trim() || null, logoUrl: form.logoUrl.trim() || null };
    try {
      if (editId) await api(`/admin/brands/${editId}`, { method: "PUT", json: body });
      else await api("/admin/brands", { method: "POST", json: body });
      setMsg(editId ? "Đã lưu thương hiệu" : "Đã thêm thương hiệu"); reset(); load();
    } catch (e) { setErr((e as Error).message); }
  }
  async function remove(b: Brand) {
    if (!confirm(`Xóa thương hiệu "${b.name}"?`)) return;
    setErr(null); setMsg(null);
    try { await api(`/admin/brands/${b.id}`, { method: "DELETE" }); setMsg(`Đã xóa "${b.name}"`); if (editId === b.id) reset(); load(); }
    catch (e) { setErr((e as Error).message); }
  }
  async function upload(e: React.ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0]; e.target.value = "";
    if (!file) return;
    setErr(null); setUploading(true);
    try { const url = await uploadImage(file); setForm((f) => ({ ...f, logoUrl: url })); }
    catch (e) { setErr(`Tải logo thất bại: ${(e as Error).message}`); }
    finally { setUploading(false); }
  }

  return (
    <div>
      <PageHeader title="Thương hiệu" description="Thương hiệu hiển thị ở trang sản phẩm và bộ lọc tìm kiếm. Không xóa được thương hiệu còn sản phẩm."
        actions={editId ? <button className="outline" onClick={reset}><Icon name="plus" />Thêm thương hiệu mới</button> : undefined} />
      <Alerts err={err} msg={msg} />
      <div className="split">
        <Card title={`Danh sách (${list.length})`} flush>
          {loading ? <Loading /> : list.length === 0 ? <EmptyState title="Chưa có thương hiệu" /> : (
            <div className="table-wrap"><table className="table">
              <thead><tr><th className="col-thumb">Logo</th><th>Tên</th><th>Quốc gia</th><th className="col-actions">Thao tác</th></tr></thead>
              <tbody>{list.map((b) => (
                <tr key={b.id} className={editId === b.id ? "is-editing" : ""}>
                  <td className="col-thumb"><span className="thumb tiny">{b.logoUrl ? <img src={b.logoUrl} alt="" width={48} height={48} /> : <span className="placeholder">{b.name.slice(0, 1)}</span>}</span></td>
                  <td><b>{b.name}</b><span className="sub mono">{b.slug}</span></td>
                  <td>{b.country || <span className="muted">—</span>}</td>
                  <td className="col-actions"><div>
                    <button className="outline btn-sm" onClick={() => { setEditId(b.id); setForm({ name: b.name, slug: b.slug, country: b.country ?? "", logoUrl: b.logoUrl ?? "" }); }}>Sửa</button>
                    <button className="outline danger btn-sm" onClick={() => remove(b)}>Xóa</button>
                  </div></td>
                </tr>
              ))}</tbody>
            </table></div>
          )}
        </Card>
        <form className="panel" onSubmit={save}>
          <div className="card-title"><span>{editId ? `Sửa thương hiệu #${editId}` : "Thêm thương hiệu"}</span></div>
          <div className="logo-pick">
            <span className="thumb tiny">{form.logoUrl ? <img src={form.logoUrl} alt="" width={48} height={48} /> : <span className="placeholder">{form.name.slice(0, 1) || "?"}</span>}</span>
            <label className="button outline">
              <Icon name="image" />{uploading ? "Đang tải lên…" : "Tải logo từ máy"}
              <input type="file" accept="image/jpeg,image/png,image/webp,image/gif" hidden disabled={uploading} onChange={upload} />
            </label>
          </div>
          <div className="form-grid" style={{ gridTemplateColumns: "1fr" }}>
            <label>Tên thương hiệu *<input value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} required maxLength={120} /></label>
            <label>Slug (URL)<input value={form.slug} onChange={(e) => setForm({ ...form, slug: e.target.value })} maxLength={140} placeholder="Để trống = tự tạo" /></label>
            <label>Quốc gia<input value={form.country} onChange={(e) => setForm({ ...form, country: e.target.value })} maxLength={80} /></label>
            <label>Logo (URL)<input value={form.logoUrl} onChange={(e) => setForm({ ...form, logoUrl: e.target.value })} maxLength={500} placeholder="URL hoặc tải lên" /></label>
          </div>
          <div className="form-actions">
            <button className="primary" disabled={uploading}>{editId ? "Lưu thay đổi" : "Thêm thương hiệu"}</button>
            {editId && <button type="button" onClick={reset}>Hủy</button>}
          </div>
        </form>
      </div>
    </div>
  );
}
