import { useRef, useState } from "react";
import Lightbox from "@/components/pdp/Lightbox";
import { imgSize } from "@/lib/img";

interface Img { url: string; altText: string; width?: number | null; height?: number | null }

/**
 * Ảnh lớn kiểu Shopee: di chuột lên ảnh để phóng to tại chỗ (zoom theo vị trí con trỏ), bấm để mở xem toàn màn hình.
 * Dải ảnh nhỏ bên dưới có nút cuộn; di chuột hoặc bấm ảnh nhỏ để đổi ảnh lớn.
 */
export default function Gallery({ images, title }: { images: Img[]; title?: string }) {
  const [i, setI] = useState(0);
  const [zoom, setZoom] = useState<{ x: number; y: number } | null>(null);
  const [open, setOpen] = useState(false);
  const strip = useRef<HTMLDivElement>(null);
  const cur = images[i] ?? images[0];
  const n = images.length;

  function move(e: React.MouseEvent<HTMLDivElement>) {
    if (e.nativeEvent instanceof PointerEvent && e.nativeEvent.pointerType === "touch") return;
    const r = e.currentTarget.getBoundingClientRect();
    setZoom({ x: ((e.clientX - r.left) / r.width) * 100, y: ((e.clientY - r.top) / r.height) * 100 });
  }
  const scroll = (d: number) => strip.current?.scrollBy({ left: d * 240, behavior: "smooth" });

  return (
    <>
      <div className={`thumb big zoomable${zoom ? " zooming" : ""}`} onMouseMove={move} onMouseLeave={() => setZoom(null)}
        onClick={() => setOpen(true)} role="button" tabIndex={0} aria-label="Phóng to ảnh"
        onKeyDown={(e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); setOpen(true); } }}>
        <img src={imgSize(cur.url, 1200)} alt={cur.altText} width={cur.width ?? 800} height={cur.height ?? 800} />
        {zoom && (
          <span className="zoom-layer" aria-hidden
            style={{ backgroundImage: `url("${imgSize(cur.url, 1200)}")`, backgroundPosition: `${zoom.x}% ${zoom.y}%` }} />
        )}
        {n > 1 && <>
          <button type="button" className="g-nav prev" aria-label="Ảnh trước" onClick={(e) => { e.stopPropagation(); setI((i - 1 + n) % n); }}>‹</button>
          <button type="button" className="g-nav next" aria-label="Ảnh sau" onClick={(e) => { e.stopPropagation(); setI((i + 1) % n); }}>›</button>
          <span className="g-count">{i + 1}/{n}</span>
        </>}
      </div>
      {n > 1 && (
        <div className="gallery-strip-wrap">
          {n > 5 && <button type="button" className="strip-nav" aria-label="Cuộn trái" onClick={() => scroll(-1)}>‹</button>}
          <div className="gallery-strip" ref={strip}>
            {images.map((im, k) => (
              <button key={im.url} type="button" className={k === i ? "active" : ""} onMouseEnter={() => setI(k)} onClick={() => setI(k)} aria-label={`Ảnh ${k + 1}`}>
                <img src={imgSize(im.url, 160)} alt="" width={80} height={80} loading="lazy" />
              </button>
            ))}
          </div>
          {n > 5 && <button type="button" className="strip-nav" aria-label="Cuộn phải" onClick={() => scroll(1)}>›</button>}
        </div>
      )}
      {open && <Lightbox images={images} start={i} title={title} onClose={() => setOpen(false)} />}
    </>
  );
}
