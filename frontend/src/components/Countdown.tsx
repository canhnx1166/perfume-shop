"use client";
import { useEffect, useState } from "react";

/** Đếm ngược tới `to`. Render rỗng ở server để tránh lệch giờ giữa server/client (hydration mismatch). */
export default function Countdown({ to, onDone }: { to: string; onDone?: () => void }) {
  const [left, setLeft] = useState<number | null>(null);
  useEffect(() => {
    const end = new Date(to).getTime();
    const tick = () => {
      const ms = Math.max(0, end - Date.now());
      setLeft(ms);
      if (ms === 0) onDone?.();
    };
    tick();
    const t = setInterval(tick, 1000);
    return () => clearInterval(t);
  }, [to, onDone]);
  if (left == null) return <span className="countdown" aria-hidden>--:--:--</span>;
  const s = Math.floor(left / 1000);
  const d = Math.floor(s / 86400);
  const parts = [Math.floor((s % 86400) / 3600), Math.floor((s % 3600) / 60), s % 60].map((n) => String(n).padStart(2, "0"));
  return (
    <span className="countdown" role="timer" aria-label="Thời gian còn lại">
      {d > 0 && <b>{d}n</b>}{parts.map((p, i) => <b key={i}>{p}</b>)}
    </span>
  );
}
