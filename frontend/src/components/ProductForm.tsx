"use client";
import Link from "next/link";
import { useRouter } from "next/navigation";
import Icon from "@/components/Icon";
import { Alerts, Card } from "@/components/admin/ui";
import { useEffect, useState } from "react";
import { api } from "@/lib/auth";
import { uploadImage } from "@/lib/upload";
import type { Brand, Category, Note } from "@/lib/api";
import type { AdminProduct } from "@/app/admin/(panel)/san-pham/page";

type NoteRef = { noteId: number; layer: string };
type Img = { url: string; altText: string };
type NewVariant = { sku: string; volumeMl: number; type: string; price: number; compareAtPrice?: number | null; costPrice: number; lowStockThreshold: number };

const moveFirst = <T,>(arr: T[], i: number) => [arr[i], ...arr.filter((_, k) => k !== i)];

/** Form tạo/sửa sản phẩm. Khi tạo mới: kèm biến thể. Khi sửa: biến thể quản lý ở bảng riêng bên dưới. */
export default function ProductForm({ product }: { product?: AdminProduct }) {
  const router = useRouter();
  const [brands, setBrands] = useState<Brand[]>([]);
  const [cats, setCats] = useState<Category[]>([]);
  const [notes, setNotes] = useState<Note[]>([]);
  const [f, setF] = useState({
    brandId: product?.brand.id ?? 0, categoryId: product?.categoryId ?? 0, name: product?.name ?? "", slug: product?.slug ?? "",
    concentration: product?.concentration ?? "EDP", gender: product?.gender ?? "UNISEX", launchYear: product?.launchYear ?? "",
    perfumer: product?.perfumer ?? "", description: product?.description ?? "", seoTitle: product?.seoTitle ?? "", seoDescription: product?.seoDescription ?? "",
  });
  const [noteRefs, setNoteRefs] = useState<NoteRef[]>(product?.notes ?? []);
  const [images, setImages] = useState<Img[]>(product?.images ?? []);
  const [variants, setVariants] = useState<NewVariant[]>([{ sku: "", volumeMl: 10, type: "DECANT", price: 0, costPrice: 0, lowStockThreshold: 3 }]);
  const [err, setErr] = useState<string | null>(null);
  const [msg, setMsg] = useState<string | null>(null);
  const [newNote, setNewNote] = useState("");
  const [uploading, setUploading] = useState(false);

  useEffect(() => {
    fetch("/api/v1/brands").then((r) => r.json()).then((b: Brand[]) => { setBrands(b); if (!product && b[0]) setF((x) => ({ ...x, brandId: x.brandId || b[0].id })); });
    fetch("/api/v1/categories").then((r) => r.json()).then(setCats);
    fetch("/api/v1/notes").then((r) => r.json()).then(setNotes);
  }, [product]);

  const set = (k: keyof typeof f) => (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>) => setF({ ...f, [k]: e.target.value });

  async function save(e: React.FormEvent) {
    e.preventDefault();
    setErr(null); setMsg(null);
    const body = {
      ...f, brandId: Number(f.brandId), categoryId: Number(f.categoryId) || null, launchYear: f.launchYear ? Number(f.launchYear) : null,
      slug: f.slug || null, perfumer: f.perfumer || null, seoTitle: f.seoTitle || null, seoDescription: f.seoDescription || null,
      notes: noteRefs, images: images.filter((i) => i.url),
      ...(product ? {} : { variants: variants.filter((v) => v.sku).map((v) => ({ ...v, sku: v.sku.toUpperCase(), compareAtPrice: v.compareAtPrice || null })) }),
    };
    try {
      if (product) { await api(`/admin/products/${product.id}`, { method: "PUT", json: body }); setMsg("Đã lưu"); router.refresh(); }
      else { const p = await api<AdminProduct>("/admin/products", { method: "POST", json: body }); router.push(`/admin/san-pham/${p.id}`); }
    } catch (e) { setErr((e as Error).message); }
  }

  async function uploadFiles(e: React.ChangeEvent<HTMLInputElement>) {
    const files = Array.from(e.target.files ?? []);
    e.target.value = "";
    if (!files.length) return;
    setErr(null); setUploading(true);
    const alt = [brands.find((b) => b.id === Number(f.brandId))?.name, f.name].filter(Boolean).join(" ");
    const added: Img[] = [];
    try {
      for (const file of files) {
        added.push({ url: await uploadImage(file), altText: alt });
      }
    } catch (e) { setErr(`Tải ảnh thất bại: ${(e as Error).message}`); }
    finally {
      setImages((cur) => [...cur.filter((i) => i.url), ...added]);
      if (added.length && product) setMsg(`Đã tải lên ${added.length} ảnh. Bấm "Lưu thay đổi" để áp dụng.`);
      setUploading(false);
    }
  }

  async function addNote() {
    if (!newNote.trim()) return;
    try { const n = await api<Note>("/admin/notes", { method: "POST", json: { name: newNote.trim() } }); setNotes([...notes, n]); setNewNote(""); }
    catch (e) { setErr((e as Error).message); }
  }

  const setNote = (i: number, patch: Partial<NoteRef>) => setNoteRefs(noteRefs.map((x, k) => (k === i ? { ...x, ...patch } : x)));
  const setVar = (i: number, patch: Partial<NewVariant>) => setVariants(variants.map((x, k) => (k === i ? { ...x, ...patch } : x)));
  const setImg = (i: number, patch: Partial<Img>) => setImages(images.map((x, k) => (k === i ? { ...x, ...patch } : x)));

  return (
    <form onSubmit={save}>
      <Alerts err={err} msg={msg} />
      <div className="form-layout">
        <div className="col">
          <Card title="Thông tin cơ bản">
            <div className="form-grid cols-2">
              <label>Thương hiệu *<select value={f.brandId} onChange={set("brandId")} required>{brands.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}</select></label>
              <label>Danh mục<select value={f.categoryId} onChange={set("categoryId")}><option value={0}>— Không chọn —</option>{cats.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}</select></label>
              <label className="span-all">Tên sản phẩm *<input value={f.name} onChange={set("name")} required maxLength={200} placeholder="VD: Sauvage" /></label>
              <label>Slug (URL)<input value={f.slug} onChange={set("slug")} maxLength={220} placeholder="Để trống = tự tạo" /></label>
              <label>Nồng độ<select value={f.concentration} onChange={set("concentration")}>{["PARFUM", "EDP", "EDT", "EDC"].map((c) => <option key={c}>{c}</option>)}</select></label>
              <label>Giới tính<select value={f.gender} onChange={set("gender")}><option value="MALE">Nam</option><option value="FEMALE">Nữ</option><option value="UNISEX">Unisex</option></select></label>
              <label>Năm ra mắt<input type="number" value={f.launchYear} onChange={set("launchYear")} min={1700} max={2100} /></label>
              <label className="span-all">Nhà pha chế<input value={f.perfumer} onChange={set("perfumer")} /></label>
              <label className="span-all">Mô tả<textarea rows={6} value={f.description} onChange={set("description")} placeholder="Tự viết mô tả, không sao chép của hãng" /></label>
            </div>
          </Card>

          <Card title="Nốt hương">
            {noteRefs.length > 0 && <div className="repeat-head notes-grid"><span>Nốt hương</span><span>Tầng hương</span><span /></div>}
            {noteRefs.map((n, i) => (
              <div key={i} className="repeat-row notes-grid">
                <select value={n.noteId} onChange={(e) => setNote(i, { noteId: Number(e.target.value) })} aria-label="Nốt hương">
                  {notes.map((x) => <option key={x.id} value={x.id}>{x.name}</option>)}
                </select>
                <select value={n.layer} onChange={(e) => setNote(i, { layer: e.target.value })} aria-label="Tầng hương">
                  <option value="TOP">Hương đầu</option><option value="MIDDLE">Hương giữa</option><option value="BASE">Hương cuối</option>
                </select>
                <button type="button" className="icon-btn" aria-label="Bỏ nốt hương" onClick={() => setNoteRefs(noteRefs.filter((_, k) => k !== i))}>×</button>
              </div>
            ))}
            {noteRefs.length === 0 && <p className="hint" style={{ marginBottom: 12 }}>Chưa gắn nốt hương nào.</p>}
            <div className="row gap wrap" style={{ marginTop: 12 }}>
              <button type="button" className="outline" onClick={() => notes[0] && setNoteRefs([...noteRefs, { noteId: notes[0].id, layer: "TOP" }])}><Icon name="plus" />Gắn nốt hương</button>
              <span className="grow" />
              <input value={newNote} onChange={(e) => setNewNote(e.target.value)} placeholder="Tên nốt hương mới" aria-label="Tên nốt hương mới" />
              <button type="button" className="outline" onClick={addNote}>Tạo nốt</button>
            </div>
          </Card>

          {!product && (
            <Card title="Biến thể (dung tích & giá)">
              <div className="repeat-head variants-grid"><span>SKU</span><span>ml</span><span>Loại</span><span>Giá bán (₫)</span><span>Giá niêm yết</span><span>Giá vốn</span><span /></div>
              {variants.map((v, i) => (
                <div key={i} className="repeat-row variants-grid">
                  <input placeholder="SKU" aria-label="SKU" value={v.sku} onChange={(e) => setVar(i, { sku: e.target.value })} />
                  <input type="number" aria-label="Dung tích ml" value={v.volumeMl} onChange={(e) => setVar(i, { volumeMl: Number(e.target.value) })} />
                  <select aria-label="Loại" value={v.type} onChange={(e) => setVar(i, { type: e.target.value })}><option value="DECANT">Chiết</option><option value="FULL">Full</option><option value="TESTER">Tester</option></select>
                  <input type="number" aria-label="Giá bán" value={v.price} onChange={(e) => setVar(i, { price: Number(e.target.value) })} />
                  <input type="number" aria-label="Giá niêm yết" placeholder="—" value={v.compareAtPrice ?? ""} onChange={(e) => setVar(i, { compareAtPrice: Number(e.target.value) || null })} />
                  <input type="number" aria-label="Giá vốn" value={v.costPrice} onChange={(e) => setVar(i, { costPrice: Number(e.target.value) })} />
                  <button type="button" className="icon-btn" aria-label="Xóa biến thể" onClick={() => setVariants(variants.filter((_, k) => k !== i))}>×</button>
                </div>
              ))}
              <div className="row gap" style={{ marginTop: 12 }}>
                <button type="button" className="outline" onClick={() => setVariants([...variants, { sku: "", volumeMl: 100, type: "FULL", price: 0, costPrice: 0, lowStockThreshold: 2 }])}><Icon name="plus" />Thêm biến thể</button>
              </div>
              <p className="hint">Tồn kho bắt đầu = 0. Nhập hàng ở trang Kho (phiếu nhập) để có giá vốn bình quân đúng.</p>
            </Card>
          )}
        </div>

        <div className="col">
          <Card title="Ảnh sản phẩm">
            <div className="img-grid">
              {images.filter((i) => i.url).map((img) => {
                const i = images.indexOf(img);
                return (
                  <div key={i} className="img-tile">
                    <img src={img.url} alt={img.altText} width={120} height={120} />
                    {i === 0 && <span className="main-flag">Ảnh chính</span>}
                    <div className="tile-actions">
                      {i !== 0 ? <button type="button" onClick={() => setImages(moveFirst(images, i))}>Đặt chính</button> : <span />}
                      <button type="button" className="del" onClick={() => setImages(images.filter((_, k) => k !== i))}>Xóa</button>
                    </div>
                  </div>
                );
              })}
              <label className="img-add">
                <Icon name="image" />{uploading ? "Đang tải lên…" : "Tải ảnh lên"}
                <input type="file" accept="image/jpeg,image/png,image/webp,image/gif" multiple hidden disabled={uploading} onChange={uploadFiles} />
              </label>
            </div>
            <p className="hint">JPG/PNG/WebP/GIF, tối đa 5 MB. Ảnh đầu tiên là ảnh đại diện.</p>
            {images.length > 0 && (
              <div className="img-meta">
                {images.map((img, i) => (
                  <div key={i} className="repeat-row">
                    <span className="num">#{i + 1}</span>
                    <div style={{ display: "grid", gap: 6 }}>
                      <input value={img.url} placeholder="URL ảnh" aria-label={`URL ảnh ${i + 1}`} onChange={(e) => setImg(i, { url: e.target.value })} />
                      <input value={img.altText} placeholder="Mô tả ảnh (alt text)" aria-label={`Alt text ảnh ${i + 1}`} onChange={(e) => setImg(i, { altText: e.target.value })} />
                    </div>
                  </div>
                ))}
              </div>
            )}
            <button type="button" className="link" style={{ marginTop: 8 }} onClick={() => setImages([...images, { url: "", altText: "" }])}>+ Thêm ảnh bằng URL</button>
          </Card>

          <Card title="SEO">
            <div className="form-grid" style={{ gridTemplateColumns: "1fr" }}>
              <label>Tiêu đề SEO <small className="muted">{f.seoTitle.length}/70</small><input value={f.seoTitle} onChange={set("seoTitle")} maxLength={70} /></label>
              <label>Mô tả SEO <small className="muted">{f.seoDescription.length}/170</small><textarea rows={3} value={f.seoDescription} onChange={set("seoDescription")} maxLength={170} /></label>
            </div>
          </Card>
        </div>
      </div>
      <div className="panel form-actions sticky" style={{ marginTop: 0 }}>
        <button className="primary" disabled={uploading}>{product ? "Lưu thay đổi" : "Tạo sản phẩm (nháp)"}</button>
        <Link className="button" href="/admin/san-pham">Hủy</Link>
        {!product && <span className="hint">Sản phẩm mới ở trạng thái Nháp, xuất bản sau khi kiểm tra.</span>}
      </div>
    </form>
  );
}
