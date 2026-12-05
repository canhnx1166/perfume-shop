"use client";
import { useEffect, useState } from "react";
import { api } from "@/lib/auth";

interface Address { id: number; recipient: string; phone: string; line1: string; ward?: string; district?: string; province: string; isDefault: boolean }
const EMPTY = { recipient: "", phone: "", line1: "", ward: "", district: "", province: "", isDefault: false };

export default function AddressesPage() {
  const [list, setList] = useState<Address[]>([]);
  const [editing, setEditing] = useState<number | "new" | null>(null);
  const [form, setForm] = useState(EMPTY);
  const [err, setErr] = useState<string | null>(null);
  useEffect(() => { api<Address[]>("/me/addresses").then(setList).catch(() => {}); }, []);

  function edit(a?: Address) {
    setErr(null);
    if (a) { setEditing(a.id); setForm({ ...EMPTY, ...a, ward: a.ward ?? "", district: a.district ?? "" }); }
    else { setEditing("new"); setForm(EMPTY); }
  }
  async function save(e: React.FormEvent) {
    e.preventDefault();
    try {
      const body = { ...form, ward: form.ward || null, district: form.district || null };
      setList(editing === "new" ? await api<Address[]>("/me/addresses", { method: "POST", json: body })
        : await api<Address[]>(`/me/addresses/${editing}`, { method: "PUT", json: body }));
      setEditing(null);
    } catch (e) { setErr((e as Error).message); }
  }
  const set = (k: keyof typeof form) => (e: React.ChangeEvent<HTMLInputElement>) =>
    setForm({ ...form, [k]: e.target.type === "checkbox" ? e.target.checked : e.target.value });

  return (
    <div className="panel">
      <div className="panel-head"><h1>Địa chỉ của tôi</h1><button className="primary" onClick={() => edit()}>+ Thêm địa chỉ</button></div>
      {editing !== null && (
        <form className="form-grid boxed" onSubmit={save}>
          <label>Họ tên<input value={form.recipient} onChange={set("recipient")} required /></label>
          <label>Số điện thoại<input value={form.phone} onChange={set("phone")} required pattern="^(0|\+84)[0-9]{9}$" /></label>
          <label className="span2">Địa chỉ<input value={form.line1} onChange={set("line1")} required /></label>
          <label>Phường/Xã<input value={form.ward} onChange={set("ward")} /></label>
          <label>Quận/Huyện<input value={form.district} onChange={set("district")} /></label>
          <label>Tỉnh/Thành phố<input value={form.province} onChange={set("province")} required /></label>
          <label className="check"><input type="checkbox" checked={form.isDefault} onChange={set("isDefault")} /> Đặt làm mặc định</label>
          {err && <p className="error span2">{err}</p>}
          <div className="row gap span2"><button className="primary">Lưu</button><button type="button" className="outline" onClick={() => setEditing(null)}>Hủy</button></div>
        </form>
      )}
      {list.length === 0 && editing === null && <p className="muted">Chưa có địa chỉ nào.</p>}
      {list.map((a) => (
        <div key={a.id} className="addr-item">
          <div><b>{a.recipient}</b> | {a.phone} {a.isDefault && <em className="tag">Mặc định</em>}<br />
            <span className="muted small">{[a.line1, a.ward, a.district, a.province].filter(Boolean).join(", ")}</span></div>
          <div className="row gap">
            <button className="link" onClick={() => edit(a)}>Sửa</button>
            {!a.isDefault && <button className="link" onClick={async () => setList(await api<Address[]>(`/me/addresses/${a.id}`, { method: "PUT", json: { ...a, isDefault: true } }))}>Đặt mặc định</button>}
            <button className="link danger" onClick={async () => setList(await api<Address[]>(`/me/addresses/${a.id}`, { method: "DELETE" }))}>Xóa</button>
          </div>
        </div>
      ))}
    </div>
  );
}
