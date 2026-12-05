"use client";
import { useState } from "react";
import { imgSize } from "@/lib/img";

interface Img { url: string; altText: string; width?: number | null; height?: number | null }

/** Ảnh lớn + dải ảnh nhỏ bên dưới; di chuột hoặc bấm vào ảnh nhỏ để đổi ảnh lớn. */
export default function Gallery({ images }: { images: Img[] }) {
  const [i, setI] = useState(0);
  const cur = images[i] ?? images[0];
  return (
    <>
      <div className="thumb big">
        <img src={cur.url} alt={cur.altText} width={cur.width ?? 800} height={cur.height ?? 800} />
      </div>
      {images.length > 1 && (
        <div className="gallery-strip">
          {images.map((im, k) => (
            <button key={im.url} type="button" className={k === i ? "active" : ""} onMouseEnter={() => setI(k)} onClick={() => setI(k)} aria-label={`Ảnh ${k + 1}`}>
              <img src={imgSize(im.url, 160)} alt="" width={80} height={80} loading="lazy" />
            </button>
          ))}
        </div>
      )}
    </>
  );
}
