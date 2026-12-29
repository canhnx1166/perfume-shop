import Link from "@/components/Link";
import { useCallback, useEffect, useState } from "react";
import { useLocation } from "react-router";
import { api } from "@/lib/auth";
import { formatVnd, type Page } from "@/lib/api";
import Icon from "@/components/Icon";
import { Alerts, EmptyState, Loading, PageHeader, Pager, StatusBadge } from "@/components/admin/ui";
import { imgSize } from "@/lib/img";

export interface AdminVariant { id: number; sku: string; volumeMl: number; type: "FULL" | "DECANT" | "TESTER"; price: number; compareAtPrice?: number; costPrice: number; stockQty: number; reservedQty: number; lowStockThreshold: number; active: boolean }
export interface AdminProduct {
  id: number; slug: string; name: string; brand: { id: number; name: string; slug: string }; categoryId?: number;
  concentration: string; gender: string; launchYear?: number; perfumer?: string; description?: string;
  status: "DRAFT" | "PUBLISHED" | "ARCHIVED"; seoTitle?: string; seoDescription?: string;
  variants: AdminVariant[]; notes: { noteId: number; layer: string }[]; images: { url: string; altText: string }[];
}
const STATUS = { DRAFT: "Nháp", PUBLISHED: "Đang bán", ARCHIVED: "Ẩn" } as const;

export default function AdminProducts() {
  const [q, setQ] = useState("");
  const [query, setQuery] = useState("");
  const [status, setStatus] = useState("");
  const [p, setP] = useState(0);
  const [page, setPage] = useState<Page<AdminProduct> | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [msg, setMsg] = useState<string | null>(null);
  const load = useCallback(() => {
    const params = new URLSearchParams({ page: String(p), size: "20" });
    if (query) params.set("q", query);
    if (status) params.set("status", status);
    api<Page<AdminProduct>>(`/admin/products?${params}`).then(setPage).catch(() => {});
  }, [p, query, status]);
  useEffect(load, [load]);
  // ô tìm kiếm trên thanh trên cùng: /admin/san-pham?q=...
  const { search } = useLocation();
  useEffect(() => { const k = new URLSearchParams(search).get("q"); if (k !== null) { setQ(k); setQuery(k); setP(0); } }, [search]);

  async function remove(x: AdminProduct) {
    if (!confirm(`Xóa hẳn sản phẩm "${x.brand.name} ${x.name}"? Thao tác này không hoàn tác được.`)) return;
    setErr(null); setMsg(null);
    try { await api(`/admin/products/${x.id}`, { method: "DELETE" }); setMsg(`Đã xóa "${x.brand.name} ${x.name}"`); load(); }
    catch (e) { setErr((e as Error).message); }
  }

  return (
    <div>
      <PageHeader title="Sản phẩm" description="Quản lý toàn bộ sản phẩm, biến thể (dung tích), giá và tồn kho."
        actions={<Link className="button primary" href="/admin/san-pham/moi"><Icon name="plus" />Thêm sản phẩm</Link>} />
      <Alerts err={err} msg={msg} />
      <form className="toolbar" role="search" onSubmit={(e) => { e.preventDefault(); setP(0); setQuery(q.trim()); }}>
        <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Tìm theo tên, thương hiệu hoặc SKU" aria-label="Tìm sản phẩm" />
        <select value={status} onChange={(e) => { setStatus(e.target.value); setP(0); }} aria-label="Lọc trạng thái">
          <option value="">Mọi trạng thái</option>{Object.entries(STATUS).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
        </select>
        <button className="outline"><Icon name="search" />Tìm</button>
        {page && <span className="count">{page.totalElements} sản phẩm</span>}
      </form>
      <section className="panel card-flush">
        {!page ? <Loading /> : page.content.length === 0 ? (
          <EmptyState title="Không có sản phẩm nào">{query || status ? "Thử bỏ bớt bộ lọc." : <Link href="/admin/san-pham/moi">Thêm sản phẩm đầu tiên</Link>}</EmptyState>
        ) : (
          <div className="table-wrap"><table className="table">
            <thead><tr><th className="col-thumb">Ảnh</th><th>Sản phẩm</th><th>Biến thể</th><th className="num">Giá</th><th className="num">Tồn (giữ)</th><th>Trạng thái</th><th className="col-actions">Thao tác</th></tr></thead>
            <tbody>
              {page.content.map((x) => (
                <tr key={x.id}>
                  <td className="col-thumb"><span className="thumb tiny">{x.images[0]?.url ? <img src={imgSize(x.images[0].url, 160)} alt="" width={48} height={48} loading="lazy" /> : <span className="placeholder">{x.name.slice(0, 1)}</span>}</span></td>
                  <td><Link href={`/admin/san-pham/${x.id}`}><b>{x.brand.name} {x.name}</b></Link> <span className="muted small">{x.concentration}</span><span className="sub mono">{x.slug}</span></td>
                  <td className="small stack mono">{x.variants.length ? x.variants.map((v) => <div key={v.id} className={v.active ? "" : "muted"}>{v.sku}</div>) : <span className="muted">Chưa có</span>}</td>
                  <td className="num stack">{x.variants.map((v) => <div key={v.id}>{formatVnd(v.price)}</div>)}</td>
                  <td className="num stack">{x.variants.map((v) => <div key={v.id} className={v.stockQty <= v.lowStockThreshold ? "low" : ""}>{v.stockQty} <span className="muted">({v.reservedQty})</span></div>)}</td>
                  <td><StatusBadge status={x.status} /></td>
                  <td className="col-actions"><div>
                    <Link className="button outline btn-sm" href={`/admin/san-pham/${x.id}`}>Sửa</Link>
                    <button className="outline danger btn-sm" onClick={() => remove(x)}>Xóa</button>
                  </div></td>
                </tr>
              ))}
            </tbody>
          </table></div>
        )}
        {page && <Pager page={p} totalPages={page.totalPages} onChange={setP} />}
      </section>
    </div>
  );
}
