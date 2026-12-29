import { useEffect, useState } from "react";
import { imgSize } from "@/lib/img";

/** Xem ảnh phóng to toàn màn hình, có ảnh nhỏ bên cạnh; ← → để chuyển, Esc để đóng. */
export default function Lightbox({ images, start, title, onClose }: {
  images: { url: string; altText?: string }[]; start: number; title?: string; onClose: () => void;
}) {
  const [i, setI] = useState(start);
  const n = images.length;
  useEffect(() => {
    const key = (e: KeyboardEvent) => {
      if (e.key === "Escape") onClose();
      if (e.key === "ArrowRight") setI((x) => (x + 1) % n);
      if (e.key === "ArrowLeft") setI((x) => (x - 1 + n) % n);
    };
    document.addEventListener("keydown", key);
    const prev = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => { document.removeEventListener("keydown", key); document.body.style.overflow = prev; };
  }, [n, onClose]);
  const cur = images[i];
  return (
    <div className="lightbox" role="dialog" aria-modal="true" aria-label={title ?? "Xem ảnh"} onClick={onClose}>
      <div className="lightbox-box" onClick={(e) => e.stopPropagation()}>
        <div className="lightbox-main">
          <img src={imgSize(cur.url, 1200)} alt={cur.altText ?? ""} />
          {n > 1 && <>
            <button type="button" className="lb-nav prev" aria-label="Ảnh trước" onClick={() => setI((i - 1 + n) % n)}>‹</button>
            <button type="button" className="lb-nav next" aria-label="Ảnh sau" onClick={() => setI((i + 1) % n)}>›</button>
          </>}
        </div>
        <aside className="lightbox-side">
          {title && <p className="lb-title">{title}</p>}
          <div className="lb-thumbs">
            {images.map((im, k) => (
              <button key={im.url + k} type="button" className={k === i ? "active" : ""} onClick={() => setI(k)} aria-label={`Ảnh ${k + 1}`}>
                <img src={imgSize(im.url, 160)} alt="" width={80} height={80} loading="lazy" />
              </button>
            ))}
          </div>
          <p className="muted small">{i + 1} / {n}</p>
        </aside>
        <button type="button" className="lb-close" aria-label="Đóng" onClick={onClose}>×</button>
      </div>
    </div>
  );
}
