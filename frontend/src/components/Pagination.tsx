import Link from "@/components/Link";

/** Phân trang dạng 1 … 4 5 [6] 7 8 … 20, giữ nguyên các tham số lọc khác. */
export default function Pagination({ page, totalPages, base, params }: {
  page: number; totalPages: number; base: string; params: URLSearchParams;
}) {
  if (totalPages <= 1) return null;
  const href = (p: number) => { const q = new URLSearchParams(params); q.set("page", String(p)); return `${base}?${q}`; };
  const pages: (number | "…")[] = [];
  for (let i = 0; i < totalPages; i++) {
    if (i === 0 || i === totalPages - 1 || Math.abs(i - page) <= 2) pages.push(i);
    else if (pages[pages.length - 1] !== "…") pages.push("…");
  }
  return (
    <nav className="pager" aria-label="Phân trang">
      {page > 0 ? <Link href={href(page - 1)} aria-label="Trang trước">‹</Link> : <span className="disabled">‹</span>}
      {pages.map((p, i) => p === "…" ? <span key={`e${i}`}>…</span>
        : <Link key={p} href={href(p)} aria-current={p === page ? "page" : undefined}>{p + 1}</Link>)}
      {page < totalPages - 1 ? <Link href={href(page + 1)} aria-label="Trang sau">›</Link> : <span className="disabled">›</span>}
    </nav>
  );
}
