import Link from "@/components/Link";
import { useNavigate, useSearchParams } from "react-router";
import Pagination from "@/components/Pagination";
import ProductCard from "@/components/ProductCard";
import Seo from "@/components/Seo";
import { useApi } from "@/lib/useApi";
import type { Brand, Category, Note, Page, ProductSummary } from "@/lib/api";

const KEYS = ["q", "brand", "category", "gender", "concentration", "note", "type", "minPrice", "maxPrice", "flashSale", "inStock", "minRating", "sort", "page"] as const;

const SORTS: [string, string][] = [["", "Liên quan"], ["newest", "Mới nhất"], ["best_selling", "Bán chạy"], ["rating", "Đánh giá"]];

export default function SearchPage() {
  const [sp] = useSearchParams();
  const navigate = useNavigate();
  const params = new URLSearchParams();
  for (const k of KEYS) { const v = sp.get(k); if (v) params.set(k, v); }
  const api = new URLSearchParams(params); api.set("size", "30");

  const res = useApi<Page<ProductSummary>>(`/products?${api}`);
  const brands = useApi<Brand[]>("/brands");
  const cats = useApi<Category[]>("/categories");
  const notes = useApi<Note[]>("/notes");
  const page = res.data;
  const val = (k: string) => params.get(k) ?? "";
  const withParam = (k: string, v: string | null) => {
    const q = new URLSearchParams(params); q.delete("page");
    if (v == null || v === "") q.delete(k); else q.set(k, v);
    return `/tim-kiem?${q}`;
  };
  const sort = val("sort");

  /** Thay cho <form action="/tim-kiem"> (GET): đổi URL trong app, không tải lại trang; bỏ ô trống cho URL gọn. */
  function submit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const q = new URLSearchParams();
    for (const [k, v] of new FormData(e.currentTarget)) if (typeof v === "string" && v) q.set(k, v);
    navigate(`/tim-kiem?${q}`);
  }

  return (
    <div className="search-page">
      <Seo title="Tìm kiếm nước hoa" noindex canonical="/" />
      <aside className="filter-panel">
        <h3>Bộ lọc</h3>
        {/* key: dựng lại form khi URL đổi hoặc danh sách chọn vừa tải xong, để giá trị mặc định khớp URL */}
        <form onSubmit={submit} key={`${params}|${!!brands.data}${!!cats.data}${!!notes.data}`}>
          {params.get("q") && <input type="hidden" name="q" value={val("q")} />}
          {sort && <input type="hidden" name="sort" value={sort} />}
          <fieldset><legend>Danh mục</legend>
            {cats.data?.map((c) => (
              <label key={c.slug}><input type="radio" name="category" value={c.slug} defaultChecked={val("category") === c.slug} /> {c.name}</label>
            ))}
            <label><input type="radio" name="category" value="" defaultChecked={!val("category")} /> Tất cả</label>
          </fieldset>
          <fieldset><legend>Thương hiệu</legend>
            <select name="brand" aria-label="Thương hiệu" defaultValue={val("brand")}>
              <option value="">Tất cả</option>
              {brands.data?.map((b) => <option key={b.slug} value={b.slug}>{b.name}</option>)}
            </select>
          </fieldset>
          <fieldset><legend>Giới tính</legend>
            <select name="gender" aria-label="Giới tính" defaultValue={val("gender")}>
              <option value="">Tất cả</option><option value="MALE">Nam</option><option value="FEMALE">Nữ</option><option value="UNISEX">Unisex</option>
            </select>
          </fieldset>
          <fieldset><legend>Loại</legend>
            <select name="type" aria-label="Loại" defaultValue={val("type")}>
              <option value="">Tất cả</option><option value="DECANT">Chiết</option><option value="FULL">Chai full</option><option value="TESTER">Tester</option>
            </select>
          </fieldset>
          <fieldset><legend>Nồng độ</legend>
            <select name="concentration" aria-label="Nồng độ" defaultValue={val("concentration")}>
              <option value="">Tất cả</option>{["PARFUM", "EDP", "EDT", "EDC"].map((c) => <option key={c}>{c}</option>)}
            </select>
          </fieldset>
          <fieldset><legend>Nốt hương</legend>
            <select name="note" aria-label="Nốt hương" defaultValue={val("note")}>
              <option value="">Tất cả</option>{notes.data?.map((n) => <option key={n.slug} value={n.slug}>{n.name}</option>)}
            </select>
          </fieldset>
          <fieldset><legend>Khoảng giá (₫)</legend>
            <div className="range">
              <input name="minPrice" type="number" min={0} step={10000} placeholder="Từ" defaultValue={val("minPrice")} />
              <span>–</span>
              <input name="maxPrice" type="number" min={0} step={10000} placeholder="Đến" defaultValue={val("maxPrice")} />
            </div>
          </fieldset>
          <fieldset><legend>Đánh giá</legend>
            {[5, 4, 3].map((r) => (
              <label key={r}><input type="radio" name="minRating" value={r} defaultChecked={val("minRating") === String(r)} /> từ {r} sao</label>
            ))}
          </fieldset>
          <fieldset><legend>Dịch vụ</legend>
            <label><input type="checkbox" name="flashSale" value="true" defaultChecked={val("flashSale") === "true"} /> Đang flash sale</label>
            <label><input type="checkbox" name="inStock" value="true" defaultChecked={val("inStock") === "true"} /> Còn hàng</label>
          </fieldset>
          <div className="filter-actions">
            <Link href={val("q") ? `/tim-kiem?q=${encodeURIComponent(val("q"))}` : "/tim-kiem"} className="button outline">Xóa tất cả</Link>
            <button className="primary">Áp dụng</button>
          </div>
        </form>
      </aside>
      <section>
        {val("q") && <p className="result-for">Kết quả tìm kiếm cho “<b>{val("q")}</b>”{page ? ` · ${page.totalElements} sản phẩm` : ""}</p>}
        <div className="sort-bar">
          <span>Sắp xếp theo</span>
          {SORTS.map(([k, label]) => (
            <Link key={k} href={withParam("sort", k)} className={sort === k ? "chip selected" : "chip"}>{label}</Link>
          ))}
          <Link href={withParam("sort", sort === "price_asc" ? "price_desc" : "price_asc")}
            className={sort.startsWith("price") ? "chip selected" : "chip"}>
            Giá {sort === "price_asc" ? "↑" : sort === "price_desc" ? "↓" : "↕"}
          </Link>
        </div>
        {res.loading && <p className="muted">Đang tải…</p>}
        {!res.loading && !page && <p>Không tải được danh sách sản phẩm. API có đang chạy không?</p>}
        {page && page.content.length === 0 && (
          <div className="panel center"><p>Không tìm thấy sản phẩm phù hợp.</p><Link href="/tim-kiem">Xem tất cả sản phẩm</Link></div>
        )}
        <div className="grid five">{page?.content.map((p) => <ProductCard key={p.slug} p={p} />)}</div>
        {page && <Pagination page={page.page} totalPages={page.totalPages} base="/tim-kiem" params={params} />}
      </section>
    </div>
  );
}
