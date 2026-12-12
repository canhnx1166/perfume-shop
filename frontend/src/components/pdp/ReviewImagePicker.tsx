import { useRef, useState } from "react";
import { api } from "@/lib/auth";
import { imgSize } from "@/lib/img";

export const MAX_REVIEW_IMAGES = 5;

/**
 * Chọn ảnh đính kèm đánh giá: tải từng ảnh lên /reviews/images ngay khi chọn, giữ URL để gửi kèm đánh giá.
 * guest: khách vãng lai xác thực bằng mã đơn + SĐT.
 */
export default function ReviewImagePicker({ value, onChange, guest }: {
  value: string[]; onChange: (urls: string[]) => void; guest?: { code: string; phone: string };
}) {
  const input = useRef<HTMLInputElement>(null);
  const [busy, setBusy] = useState(0);
  const [err, setErr] = useState<string | null>(null);

  async function pick(files: FileList | null) {
    if (!files) return;
    setErr(null);
    const list = Array.from(files).slice(0, MAX_REVIEW_IMAGES - value.length);
    if (files.length > list.length) setErr(`Tối đa ${MAX_REVIEW_IMAGES} ảnh`);
    let urls = value;
    setBusy(list.length);
    for (const f of list) {
      const fd = new FormData();
      fd.append("file", f);
      const q = guest ? `?orderCode=${encodeURIComponent(guest.code)}&phone=${encodeURIComponent(guest.phone)}` : "";
      try {
        const r = await api<{ url: string }>(`/reviews/images${q}`, { method: "POST", body: fd });
        urls = [...urls, r.url];
        onChange(urls);
      } catch (e) { setErr(`${f.name}: ${(e as Error).message}`); }
      setBusy((b) => b - 1);
    }
    if (input.current) input.current.value = "";
  }

  return (
    <div className="rv-picker">
      {value.map((u) => (
        <div key={u} className="rv-picked">
          <img src={imgSize(u, 160)} alt="" width={72} height={72} />
          <button type="button" aria-label="Bỏ ảnh" onClick={() => onChange(value.filter((x) => x !== u))}>×</button>
        </div>
      ))}
      {Array.from({ length: busy }, (_, i) => <div key={`b${i}`} className="rv-picked loading" aria-label="Đang tải ảnh" />)}
      {value.length + busy < MAX_REVIEW_IMAGES && (
        <button type="button" className="rv-add" onClick={() => input.current?.click()}>
          <span aria-hidden>📷</span> Thêm ảnh<small>{value.length}/{MAX_REVIEW_IMAGES}</small>
        </button>
      )}
      <input ref={input} type="file" accept="image/jpeg,image/png,image/webp,image/gif" multiple hidden onChange={(e) => pick(e.target.files)} />
      {err && <p className="error small">{err}</p>}
    </div>
  );
}
