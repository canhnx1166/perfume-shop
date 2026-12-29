import Link from "@/components/Link";
import { useCallback, useEffect, useRef, useState } from "react";
import Stars from "./Stars";
import Lightbox from "./pdp/Lightbox";
import ReviewImagePicker from "./pdp/ReviewImagePicker";
import { imgSize } from "@/lib/img";
import { api } from "@/lib/auth";
import { useAuth } from "@/lib/useAuth";
import type { Page } from "@/lib/api";

interface Comment { id: number; author: string; fromShop: boolean; content: string; createdAt: string; mine: boolean }
interface Review {
  id: number; author: string; rating: number; content?: string; variantLabel?: string; createdAt: string;
  images: string[]; likes: number; liked: boolean; comments: Comment[];
}
interface Summary { average?: number; count: number; distribution: Record<string, number>; withContent: number; withMedia: number }
type Filter = { kind: "all" } | { kind: "star"; star: number } | { kind: "content" } | { kind: "media" };

const fmtTime = (iso: string) => new Date(iso).toLocaleString("vi-VN", { year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit" });

/**
 * Đánh giá kiểu Shopee: điểm trung bình + bộ lọc (Tất cả / 5…1 sao / Có bình luận / Có hình ảnh),
 * mỗi đánh giá có ảnh của khách (bấm để xem lớn), nút Hữu ích và bình luận/shop phản hồi.
 */
export default function Reviews({ slug, onSummary }: { slug: string; onSummary?: (s: Summary) => void }) {
  const user = useAuth();
  const [summary, setSummary] = useState<Summary | null>(null);
  const [page, setPage] = useState<Page<Review> | null>(null);
  const [filter, setFilter] = useState<Filter>({ kind: "all" });
  const [p, setP] = useState(0);
  const [elig, setElig] = useState<{ canReview: boolean; reason?: string } | null>(null);
  const [rating, setRating] = useState(5);
  const [content, setContent] = useState("");
  const [images, setImages] = useState<string[]>([]);
  const [err, setErr] = useState<string | null>(null);
  const [viewer, setViewer] = useState<{ images: string[]; start: number; title: string } | null>(null);
  const top = useRef<HTMLElement>(null);

  const load = useCallback(() => {
    fetch(`/api/v1/products/${slug}/reviews/summary`).then((r) => r.json()).then((s: Summary) => { setSummary(s); onSummary?.(s); }).catch(() => {});
    const q = new URLSearchParams({ page: String(p), size: "6" });
    if (filter.kind === "star") q.set("rating", String(filter.star));
    if (filter.kind === "content") q.set("withContent", "true");
    if (filter.kind === "media") q.set("withMedia", "true");
    // Gửi kèm token (nếu có) để biết bình luận nào là của mình; token hỏng thì đọc như khách
    api<Page<Review>>(`/products/${slug}/reviews?${q}`)
      .catch(() => fetch(`/api/v1/products/${slug}/reviews?${q}`).then((r) => r.json()))
      .then(setPage).catch(() => {});
  }, [slug, p, filter, user]); // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(load, [load]);
  // Đến từ nút "Đánh giá" ở trang đơn mua (#danh-gia): cuộn tới khi khung đánh giá đã có dữ liệu
  useEffect(() => {
    if (elig && location.hash === "#danh-gia") document.getElementById("danh-gia")?.scrollIntoView({ behavior: "smooth" });
  }, [elig]);
  useEffect(() => {
    if (user === undefined) return;
    if (!user) { setElig({ canReview: false, reason: "Đăng nhập để đánh giá" }); return; }
    api<{ canReview: boolean; reason?: string }>(`/products/${slug}/reviews/eligibility`).then(setElig).catch(() => {});
  }, [user, slug]);

  function pick(f: Filter) { setFilter(f); setP(0); }
  function go(n: number) { setP(n); top.current?.scrollIntoView({ behavior: "smooth", block: "start" }); }
  const active = (f: Filter) => JSON.stringify(f) === JSON.stringify(filter);

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    setErr(null);
    try {
      await api(`/products/${slug}/reviews`, { method: "POST", json: { rating, content, images } });
      setElig({ canReview: false, reason: "Cảm ơn bạn đã đánh giá!" });
      setContent(""); setImages([]); setP(0); setFilter({ kind: "all" }); load();
    } catch (e) { setErr((e as Error).message); }
  }

  async function like(r: Review) {
    if (!user) { location.href = `/dang-nhap?next=${encodeURIComponent(location.pathname + "#danh-gia")}`; return; }
    try {
      const s = await api<{ likes: number; liked: boolean }>(`/reviews/${r.id}/like`, { method: r.liked ? "DELETE" : "PUT" });
      setPage((pg) => pg && { ...pg, content: pg.content.map((x) => x.id === r.id ? { ...x, ...s } : x) });
    } catch { /* bỏ qua */ }
  }

  return (
    <section className="panel pdp-section" id="danh-gia" ref={top}>
      <h2 className="pdp-h">Đánh giá sản phẩm</h2>
      {summary && (
        <div className="rating-summary">
          <div className="avg">
            <p><strong>{summary.average ?? "–"}</strong><span> trên 5</span></p>
            <Stars value={summary.average} size="lg" />
          </div>
          <div className="filters-inline">
            <button className={active({ kind: "all" }) ? "rf selected" : "rf"} onClick={() => pick({ kind: "all" })}>Tất cả ({summary.count})</button>
            {[5, 4, 3, 2, 1].map((s) => (
              <button key={s} className={active({ kind: "star", star: s }) ? "rf selected" : "rf"} onClick={() => pick({ kind: "star", star: s })}>
                {s} Sao ({summary.distribution[s] ?? 0})
              </button>
            ))}
            <button className={active({ kind: "content" }) ? "rf selected" : "rf"} onClick={() => pick({ kind: "content" })}>Có Bình Luận ({summary.withContent ?? 0})</button>
            <button className={active({ kind: "media" }) ? "rf selected" : "rf"} onClick={() => pick({ kind: "media" })}>Có Hình Ảnh ({summary.withMedia ?? 0})</button>
          </div>
        </div>
      )}
      {elig?.canReview ? (
        <form className="review-form" onSubmit={submit}>
          <p className="small"><b>Viết đánh giá của bạn</b></p>
          <div className="star-input" role="radiogroup" aria-label="Chọn số sao">
            {[1, 2, 3, 4, 5].map((s) => (
              <button key={s} type="button" role="radio" aria-checked={rating === s} onClick={() => setRating(s)}
                className={s <= rating ? "on" : ""} aria-label={`${s} sao`}>★</button>
            ))}
          </div>
          <textarea value={content} onChange={(e) => setContent(e.target.value)} maxLength={2000}
            placeholder="Mùi hương, độ lưu hương, độ tỏa… (không bắt buộc)" />
          <ReviewImagePicker value={images} onChange={setImages} />
          {err && <p className="error">{err}</p>}
          <button className="primary">Gửi đánh giá</button>
        </form>
      ) : elig?.reason && (
        <div className="review-howto">
          <p><b>{elig.reason}</b></p>
          <ul>
            <li>Đã mua và nhận hàng bằng tài khoản: {user === null
              ? <Link href={`/dang-nhap?next=${encodeURIComponent(location.pathname + "#danh-gia")}`}>đăng nhập</Link>
              : "đăng nhập"} rồi viết đánh giá (kèm ảnh) ngay tại đây.</li>
            <li>Mua không cần tài khoản: vào <Link href="/don-hang">Tra cứu đơn</Link>, nhập mã đơn và số điện thoại để đánh giá.</li>
            <li>Muốn hỏi thêm người đã mua: {user === null ? "đăng nhập rồi " : ""}bấm <b>Bình luận</b> dưới một đánh giá.</li>
          </ul>
        </div>
      )}
      {page && page.content.length === 0 && (
        <div className="review-empty">
          <span aria-hidden>☆</span>
          <p className="muted">{filter.kind === "all" ? "Chưa có đánh giá nào" : "Không có đánh giá phù hợp bộ lọc"}</p>
        </div>
      )}
      <ul className="review-list">
        {page?.content.map((r) => (
          <li key={r.id} className="review-item">
            <span className="rv-avatar" aria-hidden>{r.author.slice(0, 1).toUpperCase()}</span>
            <div className="rv-body">
              <b className="rv-author">{r.author}</b>
              <Stars value={r.rating} />
              <p className="muted small rv-meta">{fmtTime(r.createdAt)}{r.variantLabel ? ` | Phân loại hàng: ${r.variantLabel}` : ""}</p>
              {r.content && <p className="rv-content">{r.content}</p>}
              {r.images?.length > 0 && (
                <div className="rv-images">
                  {r.images.map((u, k) => (
                    <button key={u} type="button" onClick={() => setViewer({ images: r.images, start: k, title: `Đánh giá của ${r.author}` })} aria-label={`Xem ảnh ${k + 1}`}>
                      <img src={imgSize(u, 160)} alt="" width={72} height={72} loading="lazy" />
                    </button>
                  ))}
                </div>
              )}
              <button type="button" className={`rv-like${r.liked ? " on" : ""}`} onClick={() => like(r)} aria-pressed={r.liked}>
                👍 {r.likes > 0 ? r.likes : "Hữu ích?"}
              </button>
              <ReviewComments review={r} loggedIn={!!user} onChange={load} />
            </div>
          </li>
        ))}
      </ul>
      {page && page.totalPages > 1 && (
        <div className="pager">
          <button disabled={p === 0} onClick={() => go(p - 1)} aria-label="Trang trước">‹</button>
          {Array.from({ length: page.totalPages }, (_, k) => k).filter((k) => Math.abs(k - p) <= 2 || k === 0 || k === page.totalPages - 1)
            .map((k, idx, arr) => (
              <span key={k} className="pager-item">
                {idx > 0 && k - arr[idx - 1] > 1 && <span className="muted">…</span>}
                <button className={k === p ? "current" : ""} aria-current={k === p ? "page" : undefined} onClick={() => go(k)}>{k + 1}</button>
              </span>
            ))}
          <button disabled={p >= page.totalPages - 1} onClick={() => go(p + 1)} aria-label="Trang sau">›</button>
        </div>
      )}
      {viewer && <Lightbox images={viewer.images.map((url) => ({ url }))} start={viewer.start} title={viewer.title} onClose={() => setViewer(null)} />}
    </section>
  );
}

/** Bình luận dưới một đánh giá: ai có tài khoản cũng hỏi thêm được; shop (admin) trả lời hiện nhãn "Shop phản hồi". */
function ReviewComments({ review, loggedIn, onChange }: { review: Review; loggedIn: boolean; onChange: () => void }) {
  const [open, setOpen] = useState(false);
  const [text, setText] = useState("");
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState<string | null>(null);
  const comments = review.comments ?? [];

  async function send(e: React.FormEvent) {
    e.preventDefault();
    if (!text.trim()) return;
    setBusy(true); setErr(null);
    try {
      await api(`/reviews/${review.id}/comments`, { method: "POST", json: { content: text } });
      setText(""); setOpen(false); onChange();
    } catch (e) { setErr((e as Error).message); } finally { setBusy(false); }
  }
  async function remove(id: number) {
    if (!confirm("Xóa bình luận này?")) return;
    try { await api(`/reviews/comments/${id}`, { method: "DELETE" }); onChange(); }
    catch (e) { setErr((e as Error).message); }
  }

  return (
    <div className="review-comments">
      {comments.length > 0 && (
        <ul>
          {comments.map((c) => (
            <li key={c.id} className={c.fromShop ? "from-shop" : ""}>
              <div className="review-head">
                <b>{c.author}</b>
                <span className="muted small">{new Date(c.createdAt).toLocaleDateString("vi-VN")}</span>
                {c.mine && <button type="button" className="link-btn small" onClick={() => remove(c.id)}>Xóa</button>}
              </div>
              <p>{c.content}</p>
            </li>
          ))}
        </ul>
      )}
      {open ? (
        <form className="comment-form" onSubmit={send}>
          <textarea value={text} onChange={(e) => setText(e.target.value)} maxLength={1000} autoFocus
            placeholder={`Trả lời ${review.author}…`} />
          {err && <p className="error">{err}</p>}
          <div className="row-actions">
            <button className="primary btn-sm" disabled={busy || !text.trim()}>Gửi bình luận</button>
            <button type="button" className="outline btn-sm" onClick={() => { setOpen(false); setErr(null); }}>Hủy</button>
          </div>
        </form>
      ) : loggedIn ? (
        <button type="button" className="link-btn small" onClick={() => setOpen(true)}>
          Bình luận{comments.length ? ` (${comments.length})` : ""}
        </button>
      ) : (
        <Link className="small" href={`/dang-nhap?next=${encodeURIComponent(location.pathname + "#danh-gia")}`}>Đăng nhập để bình luận</Link>
      )}
    </div>
  );
}
