import Link from "@/components/Link";
import { useRouter } from "@/lib/router";
import { useCallback, useEffect, useState } from "react";
import { useParams } from "react-router";
import ProductForm from "@/components/ProductForm";
import { api } from "@/lib/auth";
import { formatVnd } from "@/lib/api";
import Icon from "@/components/Icon";
import { Alerts, Card, EmptyState, Loading, PageHeader, StatusBadge } from "@/components/admin/ui";
import type { AdminProduct, AdminVariant } from "./ProductsPage";

export default function EditProduct() {
  const { id } = useParams<{ id: string }>();
  const router = useRouter();
  const [p, setP] = useState<AdminProduct | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [nv, setNv] = useState({ sku: "", volumeMl: 100, type: "FULL", price: 0, compareAtPrice: "", costPrice: 0, lowStockThreshold: 2 });
  const load = useCallback(() => { api<AdminProduct>(`/admin/products/${id}`).then(setP).catch((e) => setErr(e.message)); }, [id]);
  useEffect(load, [load]);
  if (!p) return err ? <p className="error">{err}</p> : <Loading />;

  async function status(s: string) {
    setErr(null);
    try { setP(await api<AdminProduct>(`/admin/products/${id}/status`, { method: "PATCH", json: { status: s } })); } catch (e) { setErr((e as Error).message); }
  }
  async function saveVariant(v: AdminVariant) {
    setErr(null);
    try { await api(`/admin/variants/${v.id}`, { method: "PUT", json: v }); load(); } catch (e) { setErr((e as Error).message); }
  }
  async function addVariant(e: React.FormEvent) {
    e.preventDefault(); setErr(null);
    try { await api(`/admin/products/${id}/variants`, { method: "POST", json: { ...nv, compareAtPrice: Number(nv.compareAtPrice) || null } }); load(); setNv({ ...nv, sku: "" }); }
    catch (e) { setErr((e as Error).message); }
  }
  async function remove() {
    if (!p || !confirm(`Xóa hẳn sản phẩm "${p.brand.name} ${p.name}"? Thao tác này không hoàn tác được.`)) return;
    setErr(null);
    try { await api(`/admin/products/${id}`, { method: "DELETE" }); router.push("/admin/san-pham"); } catch (e) { setErr((e as Error).message); }
  }
  const edit = (vid: number, patch: Partial<AdminVariant>) => setP({ ...p, variants: p.variants.map((v) => v.id === vid ? { ...v, ...patch } : v) });

  const TYPE = { DECANT: "Chiết", FULL: "Full", TESTER: "Tester" } as const;
  return (
    <div>
      <PageHeader
        title={<span className="row gap wrap">{p.brand.name} {p.name} <StatusBadge status={p.status} /></span>}
        description={<span className="mono">{p.slug}</span>}
        actions={<>
          {p.status === "PUBLISHED" && <Link className="button outline" href={`/nuoc-hoa/${p.brand.slug}/${p.slug}`} target="_blank"><Icon name="external" />Xem trên cửa hàng</Link>}
          {p.status !== "PUBLISHED" && <button className="primary" onClick={() => status("PUBLISHED")}>Xuất bản</button>}
          {p.status === "PUBLISHED" && <button className="outline" onClick={() => status("ARCHIVED")}>Ẩn khỏi cửa hàng</button>}
          <button className="outline danger" onClick={remove}>Xóa</button>
        </>} />
      <Alerts err={err} />

      <Card title="Biến thể (dung tích & giá)" flush>
        <div className="table-wrap"><table className="table">
          <thead><tr><th>SKU</th><th className="num">ml</th><th>Loại</th><th className="num">Giá bán</th><th className="num">Giá niêm yết</th><th className="num">Giá vốn</th><th className="num">Ngưỡng</th><th className="num">Tồn / giữ</th><th className="col-actions">Thao tác</th></tr></thead>
          <tbody>
            {p.variants.length === 0 && <tr><td colSpan={9}><EmptyState title="Chưa có biến thể">Thêm ít nhất một biến thể để có thể xuất bản.</EmptyState></td></tr>}
            {p.variants.map((v) => (
              <tr key={v.id} className={v.active ? "" : "muted"}>
                <td className="mono">{v.sku}{!v.active && <span className="sub">Ngừng bán</span>}</td>
                <td className="num"><input type="number" aria-label="Dung tích ml" value={v.volumeMl} onChange={(e) => edit(v.id, { volumeMl: Number(e.target.value) })} className="w-sm" /></td>
                <td><select aria-label="Loại" value={v.type} onChange={(e) => edit(v.id, { type: e.target.value as AdminVariant["type"] })}>{Object.entries(TYPE).map(([k, l]) => <option key={k} value={k}>{l}</option>)}</select></td>
                <td className="num"><input type="number" aria-label="Giá bán" value={v.price} onChange={(e) => edit(v.id, { price: Number(e.target.value) })} className="w-md" /></td>
                <td className="num"><input type="number" aria-label="Giá niêm yết" value={v.compareAtPrice ?? ""} onChange={(e) => edit(v.id, { compareAtPrice: Number(e.target.value) || undefined })} className="w-md" /></td>
                <td className="num" title="Cập nhật tự động khi nhập kho">{formatVnd(v.costPrice)}</td>
                <td className="num"><input type="number" aria-label="Ngưỡng cảnh báo" value={v.lowStockThreshold} onChange={(e) => edit(v.id, { lowStockThreshold: Number(e.target.value) })} className="w-sm" /></td>
                <td className={`num ${v.stockQty <= v.lowStockThreshold ? "low" : ""}`}>{v.stockQty} / {v.reservedQty}</td>
                <td className="col-actions"><div>
                  <button className="outline btn-sm" onClick={() => saveVariant(v)}>Lưu</button>
                  {v.active && <button className="outline danger btn-sm" onClick={async () => { await api(`/admin/variants/${v.id}`, { method: "DELETE" }); load(); }}>Ngừng bán</button>}
                </div></td>
              </tr>
            ))}
          </tbody>
        </table></div>
        <form className="repeat-row variants-grid" style={{ padding: "12px 20px", borderTop: "1px solid var(--line)" }} onSubmit={addVariant}>
          <input placeholder="SKU mới" aria-label="SKU mới" value={nv.sku} onChange={(e) => setNv({ ...nv, sku: e.target.value })} required />
          <input type="number" aria-label="Dung tích ml" value={nv.volumeMl} onChange={(e) => setNv({ ...nv, volumeMl: Number(e.target.value) })} />
          <select aria-label="Loại" value={nv.type} onChange={(e) => setNv({ ...nv, type: e.target.value })}>{Object.entries(TYPE).map(([k, l]) => <option key={k} value={k}>{l}</option>)}</select>
          <input type="number" placeholder="Giá bán" aria-label="Giá bán" value={nv.price} onChange={(e) => setNv({ ...nv, price: Number(e.target.value) })} />
          <input type="number" placeholder="Giá niêm yết" aria-label="Giá niêm yết" value={nv.compareAtPrice} onChange={(e) => setNv({ ...nv, compareAtPrice: e.target.value })} />
          <button className="primary" style={{ gridColumn: "span 2" }}><Icon name="plus" />Thêm biến thể</button>
        </form>
      </Card>

      <ProductForm product={p} />
    </div>
  );
}
