// Thành phần giao diện dùng chung cho trang quản trị (style ở app/admin/admin.css).
import type { ReactNode } from "react";

export function PageHeader({ title, description, actions }: { title: ReactNode; description?: ReactNode; actions?: ReactNode }) {
  return (
    <div className="page-head">
      <div><h1>{title}</h1>{description && <p>{description}</p>}</div>
      {actions && <div className="actions">{actions}</div>}
    </div>
  );
}

export function Card({ title, actions, children, flush, className }: { title?: ReactNode; actions?: ReactNode; children: ReactNode; flush?: boolean; className?: string }) {
  return (
    <section className={["panel", flush ? "card-flush" : "", className ?? ""].join(" ").trim()}>
      {title && <div className="card-title" style={flush ? { margin: 0, padding: "16px 20px" } : undefined}><span>{title}</span>{actions && <span className="row gap">{actions}</span>}</div>}
      {children}
    </section>
  );
}

export function Alerts({ err, msg }: { err?: string | null; msg?: string | null }) {
  return <>{err && <p className="error" role="alert">{err}</p>}{msg && <p className="ok" role="status">{msg}</p>}</>;
}

export function EmptyState({ title, children }: { title: string; children?: ReactNode }) {
  return <div className="empty-state"><b>{title}</b>{children}</div>;
}

export function Loading({ text = "Đang tải…" }: { text?: string }) {
  return <div className="loading" role="status">{text}</div>;
}

const PRODUCT_STATUS = { DRAFT: "Nháp", PUBLISHED: "Đang bán", ARCHIVED: "Ẩn" } as const;
export function StatusBadge({ status }: { status: keyof typeof PRODUCT_STATUS }) {
  return <span className={`status p-${status}`}>{PRODUCT_STATUS[status]}</span>;
}

export function Pager({ page, totalPages, onChange }: { page: number; totalPages: number; onChange: (p: number) => void }) {
  if (totalPages <= 1) return null;
  return (
    <div className="pager">
      <button type="button" aria-label="Trang trước" disabled={page === 0} onClick={() => onChange(page - 1)}>‹</button>
      <span>Trang {page + 1}/{totalPages}</span>
      <button type="button" aria-label="Trang sau" disabled={page >= totalPages - 1} onClick={() => onChange(page + 1)}>›</button>
    </div>
  );
}
