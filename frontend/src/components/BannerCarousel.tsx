"use client";
import Link from "next/link";
import { useEffect, useState } from "react";
import type { Banner } from "@/lib/api";

export default function BannerCarousel({ banners }: { banners: Banner[] }) {
  const [i, setI] = useState(0);
  const [paused, setPaused] = useState(false);
  useEffect(() => {
    if (banners.length < 2 || paused) return;
    const t = setInterval(() => setI((x) => (x + 1) % banners.length), 5000);
    return () => clearInterval(t);
  }, [banners.length, paused]);
  if (banners.length === 0) return null;
  const b = banners[i];
  return (
    <div className="carousel" onMouseEnter={() => setPaused(true)} onMouseLeave={() => setPaused(false)}
      aria-roledescription="carousel">
      <Link href={b.linkUrl ?? "/tim-kiem"} className="slide">
        <div className="slide-text">
          <span className="slide-kicker">Bộ sưu tập · {String(i + 1).padStart(2, "0")}/{String(banners.length).padStart(2, "0")}</span>
          <h2>{b.title}</h2>
          {b.subtitle && <p>{b.subtitle}</p>}
          <span className="slide-cta">Xem ngay <span className="arrow" aria-hidden>→</span></span>
        </div>
        <div className="slide-media" aria-hidden>
          <span className="slide-blob" />
          {b.imageUrl && <>
            {/* bản mờ lệch sang trái tạo hiệu ứng chuyển động (motion blur) */}
            <span className="slide-ghost" style={{ backgroundImage: `url(${b.imageUrl})` }} />
            <span className="slide-img" style={{ backgroundImage: `url(${b.imageUrl})` }} />
          </>}
        </div>
      </Link>
      {banners.length > 1 && (
        <>
          <button className="nav prev" aria-label="Banner trước" onClick={() => setI((i - 1 + banners.length) % banners.length)}>‹</button>
          <button className="nav next" aria-label="Banner sau" onClick={() => setI((i + 1) % banners.length)}>›</button>
          <div className="dots">
            {banners.map((x, k) => (
              <button key={x.id} aria-label={`Banner ${k + 1}`} aria-current={k === i} onClick={() => setI(k)} />
            ))}
          </div>
        </>
      )}
    </div>
  );
}
