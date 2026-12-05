"use client";
import { useEffect, useMemo, useState } from "react";
import { api } from "@/lib/auth";
import type { Category } from "@/lib/api";
import Icon from "@/components/Icon";
import { Alerts, Card, EmptyState, Loading, PageHeader } from "@/components/admin/ui";

type Form = { name: string; slug: string; parentId: number };
const empty: Form = { name: "", slug: "", parentId: 0 };

/** Sắp xếp dạng cây: cha trước, con thụt vào sau. */
function tree(list: Category[]) {
  const out: { c: Category; depth: number }[] = [];
  const ids = new Set(list.map((c) => c.id));
  const walk = (parent: number | undefined, depth: number) => {
    for (const c of list) {
      const p = c.parentId && ids.has(c.parentId) ? c.parentId : undefined;
      if (p === parent) { out.push({ c, depth }); if (depth < 20) walk(c.id, depth + 1); }
    }
  };
  walk(undefined, 0);
  return out;
}

export default function Categories() {
  const [list, setList] = useState<Category[]>([]);
  const [form, setForm] = useState<Form>(empty);
  const [editId, setEditId] = useState<number | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [msg, setMsg] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const load = () => fetch("/api/v1/categories", { cache: "no-store" }).then((r) => r.json()).then(setList).catch((e) => setErr(e.message)).finally(() => setLoading(false));
  useEffect(() => { load(); }, []);
  const rows = useMemo(() => tree(list), [list]);
  const name = (id?: number) => list.find((c) => c.id === id)?.name;

  // Không cho chọn chính nó hoặc con cháu của nó làm cha
  const blocked = useMemo(() => {
    const s = new Set<number>();
    if (!editId) return s;
    s.add(editId);
    let grew = true;
    while (grew) { grew = false; for (const c of list) if (c.parentId && s.has(c.parentId) && !s.has(c.id)) { s.add(c.id); grew = true; } }
    return s;
  }, [editId, list]);

  const reset = () => { setForm(empty); setEditId(null); };

  async function save(e: React.FormEvent) {
    e.preventDefault(); setErr(null); setMsg(null);
    const body = { name: form.name.trim(), slug: form.slug.trim() || null, parentId: form.parentId || null };
    try {
      if (editId) await api(`/admin/categories/${editId}`, { method: "PUT", json: body });
      else await api("/admin/categories", { method: "POST", json: body });
      setMsg(editId ? "Đã lưu danh mục" : "Đã thêm danh mục"); reset(); load();
    } catch (e) { setErr((e as Error).message); }
  }
  async function remove(c: Category) {
    if (!confirm(`Xóa danh mục "${c.name}"?`)) return;
    setErr(null); setMsg(null);
    try { await api(`/admin/categories/${c.id}`, { method: "DELETE" }); setMsg(`Đã xóa "${c.name}"`); if (editId === c.id) reset(); load(); }
    catch (e) { setErr((e as Error).message); }
  }

  return (
    <div>
      <PageHeader title="Danh mục" description="Sắp xếp sản phẩm theo cây danh mục cha / con. Không xóa được danh mục còn sản phẩm hoặc danh mục con."
        actions={editId ? <button className="outline" onClick={reset}><Icon name="plus" />Thêm danh mục mới</button> : undefined} />
      <Alerts err={err} msg={msg} />
      <div className="split">
        <Card title={`Cây danh mục (${list.length})`} flush>
          {loading ? <Loading /> : list.length === 0 ? <EmptyState title="Chưa có danh mục" /> : (
            <div className="table-wrap"><table className="table">
              <thead><tr><th>Tên</th><th>Danh mục cha</th><th className="col-actions">Thao tác</th></tr></thead>
              <tbody>{rows.map(({ c, depth }) => (
                <tr key={c.id} className={editId === c.id ? "is-editing" : ""}>
                  <td style={{ paddingLeft: 12 + depth * 24 }}>{depth > 0 && <span className="tree-indent" aria-hidden>└─ </span>}<b>{c.name}</b><span className="sub mono" style={{ paddingLeft: depth ? 28 : 0 }}>{c.slug}</span></td>
                  <td>{name(c.parentId) ?? <span className="muted">Gốc</span>}</td>
                  <td className="col-actions"><div>
                    <button className="outline btn-sm" onClick={() => { setEditId(c.id); setForm({ name: c.name, slug: c.slug, parentId: c.parentId ?? 0 }); }}>Sửa</button>
                    <button className="outline danger btn-sm" onClick={() => remove(c)}>Xóa</button>
                  </div></td>
                </tr>
              ))}</tbody>
            </table></div>
          )}
        </Card>
        <form className="panel" onSubmit={save}>
          <div className="card-title"><span>{editId ? `Sửa danh mục #${editId}` : "Thêm danh mục"}</span></div>
          <div className="form-grid" style={{ gridTemplateColumns: "1fr" }}>
            <label>Tên danh mục *<input value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} required maxLength={120} /></label>
            <label>Slug (URL)<input value={form.slug} onChange={(e) => setForm({ ...form, slug: e.target.value })} maxLength={140} placeholder="Để trống = tự tạo" /></label>
            <label>Danh mục cha
              <select value={form.parentId} onChange={(e) => setForm({ ...form, parentId: Number(e.target.value) })}>
                <option value={0}>— Không có (cấp gốc) —</option>
                {rows.filter(({ c }) => !blocked.has(c.id)).map(({ c, depth }) => <option key={c.id} value={c.id}>{"\u00a0\u00a0".repeat(depth)}{depth ? "└ " : ""}{c.name}</option>)}
              </select>
            </label>
          </div>
          <div className="form-actions">
            <button className="primary">{editId ? "Lưu thay đổi" : "Thêm danh mục"}</button>
            {editId && <button type="button" onClick={reset}>Hủy</button>}
          </div>
        </form>
      </div>
    </div>
  );
}
