import Link from "@/components/Link";
import { useCallback, useEffect, useState } from "react";
import Stars from "./Stars";
import { api } from "@/lib/auth";
import { useAuth } from "@/lib/useAuth";
import type { Page } from "@/lib/api";

interface Comment { id: number; author: string; fromShop: boolean; content: string; createdAt: string; mine: boolean }
interface Review { id: number; author: string; rating: number; content?: string; variantLabel?: string; createdAt: string; comments: Comment[] }
interface Summary { average?: number; count: number; distribution: Record<string, number> }

export default function Reviews({ slug }: { slug: string }) {
  const user = useAuth();
  const [summary, setSummary] = useState<Summary | null>(null);
  const [page, setPage] = useState<Page<Review> | null>(null);
  const [filter, setFilter] = useState<number | null>(null);
  const [p, setP] = useState(0);
  const [elig, setElig] = useState<{ canReview: boolean; reason?: string } | null>(null);
  const [rating, setRating] = useState(5);
  const [content, setContent] = useState("");
  const [err, setErr] = useState<string | null>(null);

  const load = useCallback(() => {
    fetch(`/api/v1/products/${slug}/reviews/summary`).then((r) => r.json()).then(setSummary).catch(() => {});
    const q = new URLSearchParams({ page: String(p), size: "5" });
    if (filter) q.set("rating", String(filter));
    // Gửi kèm token (nếu có) để biết bình luận nào là của mình; token hỏng thì đọc như khách
    api<Page<Review>>(`/products/${slug}/reviews?${q}`)
      .catch(() => fetch(`/api/v1/products/${slug}/reviews?${q}`).then((r) => r.json()))
      .then(setPage).catch(() => {});
  }, [slug, p, filter, user]);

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

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    setErr(null);
    try {
      await api(`/products/${slug}/reviews`, { method: "POST", json: { rating, content } });
      setElig({ canReview: false, reason: "Cảm ơn bạn đã đánh giá!" });
      setContent(""); setP(0); setFilter(null); load();
    } catch (e) { setErr((e as Error).message); }
  }

  return (
    <section className="panel" id="danh-gia">
      <h2>Đánh giá sản phẩm</h2>
      {summary && (
        <div className="rating-summary">
          <div className="avg">
            <strong>{summary.average ?? "–"}</strong><span>trên 5</span>
            <Stars value={summary.average} size="lg" />
            <span className="muted small">{summary.count} đánh giá</span>
          </div>
          <div className="filters-inline">
            <button className={filter == null ? "chip selected" : "chip"} onClick={() => { setFilter(null); setP(0); }}>Tất cả</button>
            {[5, 4, 3, 2, 1].map((s) => (
              <button key={s} className={filter === s ? "chip selected" : "chip"} onClick={() => { setFilter(s); setP(0); }}>
                {s} sao ({summary.distribution[s] ?? 0})
              </button>
            ))}
          </div>
        </div>
      )}
      {elig?.canReview ? (
        <form className="review-form" onSubmit={submit}>
          <div className="star-input" role="radiogroup" aria-label="Chọn số sao">
            {[1, 2, 3, 4, 5].map((s) => (
              <button key={s} type="button" role="radio" aria-checked={rating === s} onClick={() => setRating(s)}
                className={s <= rating ? "on" : ""} aria-label={`${s} sao`}>★</button>
            ))}
          </div>
          <textarea value={content} onChange={(e) => setContent(e.target.value)} maxLength={2000}
            placeholder="Mùi hương, độ lưu hương, độ tỏa… (không bắt buộc)" />
          {err && <p className="error">{err}</p>}
          <button className="primary">Gửi đánh giá</button>
        </form>
      ) : elig?.reason && (
        <div className="review-howto">
          <p><b>{elig.reason}</b></p>
          <ul>
            <li>Đã mua và nhận hàng bằng tài khoản: {user === null
              ? <Link href={`/dang-nhap?next=${encodeURIComponent(location.pathname + "#danh-gia")}`}>đăng nhập</Link>
              : "đăng nhập"} rồi viết đánh giá ngay tại đây.</li>
            <li>Mua không cần tài khoản: vào <Link href="/don-hang">Tra cứu đơn</Link>, nhập mã đơn và số điện thoại để đánh giá.</li>
            <li>Muốn hỏi thêm người đã mua: {user === null ? "đăng nhập rồi " : ""}bấm <b>Bình luận</b> dưới một đánh giá.</li>
          </ul>
        </div>
      )}
      {page && page.content.length === 0 && <p className="muted">Chưa có đánh giá nào{filter ? ` ${filter} sao` : ""}. Khi có đánh giá, bạn bình luận được ngay bên dưới từng đánh giá.</p>}
      <ul className="review-list">
        {page?.content.map((r) => (
          <li key={r.id}>
            <div className="review-head"><b>{r.author}</b><Stars value={r.rating} /></div>
            <p className="muted small">{new Date(r.createdAt).toLocaleDateString("vi-VN")}{r.variantLabel ? ` · Phân loại: ${r.variantLabel}` : ""}</p>
            {r.content && <p>{r.content}</p>}
            <ReviewComments review={r} loggedIn={!!user} onChange={load} />
          </li>
        ))}
      </ul>
      {page && page.totalPages > 1 && (
        <div className="pager">
          <button disabled={p === 0} onClick={() => setP(p - 1)}>‹</button>
          <span>{p + 1}/{page.totalPages}</span>
          <button disabled={p >= page.totalPages - 1} onClick={() => setP(p + 1)}>›</button>
        </div>
      )}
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
