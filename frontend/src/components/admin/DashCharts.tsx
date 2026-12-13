// Biểu đồ SVG tự vẽ cho trang Tổng quan quản trị (không thêm thư viện): đường doanh thu/đơn, đồng hồ mục tiêu, vòng tròn danh mục.
import { useEffect, useRef, useState } from "react";

/** Đo chiều rộng phần tử để vẽ SVG đúng kích thước (chữ trục không bị kéo giãn). */
function useWidth<T extends HTMLElement>(fallback = 600) {
  const ref = useRef<T>(null);
  const [w, setW] = useState(fallback);
  useEffect(() => {
    const el = ref.current;
    if (!el) return;
    const ro = new ResizeObserver(([e]) => setW(Math.max(240, Math.round(e.contentRect.width))));
    ro.observe(el);
    return () => ro.disconnect();
  }, []);
  return [ref, w] as const;
}

/** Đường cong monotone (Fritsch–Carlson): mượt nhưng không vọt quá điểm dữ liệu, không xuống dưới 0. */
function monotonePath(pts: [number, number][]) {
  const n = pts.length;
  if (n === 0) return "";
  if (n === 1) return `M${pts[0][0]},${pts[0][1]}`;
  const dx: number[] = [], m: number[] = [];
  for (let i = 0; i < n - 1; i++) { dx.push(pts[i + 1][0] - pts[i][0]); m.push((pts[i + 1][1] - pts[i][1]) / dx[i]); }
  const t: number[] = [m[0]];
  for (let i = 1; i < n - 1; i++) t.push(m[i - 1] * m[i] <= 0 ? 0 : (3 * (dx[i - 1] + dx[i])) / ((2 * dx[i] + dx[i - 1]) / m[i - 1] + (dx[i] + 2 * dx[i - 1]) / m[i]));
  t.push(m[n - 2]);
  let d = `M${pts[0][0]},${pts[0][1]}`;
  for (let i = 0; i < n - 1; i++) {
    const h = dx[i] / 3;
    d += ` C${pts[i][0] + h},${pts[i][1] + h * t[i]} ${pts[i + 1][0] - h},${pts[i + 1][1] - h * t[i + 1]} ${pts[i + 1][0]},${pts[i + 1][1]}`;
  }
  return d;
}

/** Mốc trục tròn số: 0, step, 2·step… ≥ max (4 khoảng). */
function niceMax(max: number, ticks = 4) {
  if (max <= 0) return ticks;
  const raw = max / ticks;
  const mag = 10 ** Math.floor(Math.log10(raw));
  const step = [1, 2, 2.5, 5, 10].map((k) => k * mag).find((s) => s >= raw) ?? 10 * mag;
  return step * ticks;
}

export interface LinePoint { label: string; title: string; a: number; b: number }

export function RevenueLineChart({ points, formatA, formatAxis, labelA, labelB }: {
  points: LinePoint[]; formatA: (n: number) => string; formatAxis: (n: number) => string; labelA: string; labelB: string;
}) {
  const [ref, W] = useWidth<HTMLDivElement>();
  const [hover, setHover] = useState<number | null>(null);
  const H = 240, L = 52, R = 12, T = 16, B = 28;
  const iw = W - L - R, ih = H - T - B;
  const maxA = niceMax(Math.max(0, ...points.map((p) => p.a)));
  const maxB = niceMax(Math.max(0, ...points.map((p) => p.b)));
  const x = (i: number) => L + (points.length <= 1 ? iw / 2 : (i * iw) / (points.length - 1));
  const ya = (v: number) => T + ih - (v / maxA) * ih;
  const yb = (v: number) => T + ih - (v / maxB) * ih;
  const every = Math.max(1, Math.ceil(points.length / Math.max(2, Math.floor(iw / 64))));
  const step = points.length > 1 ? iw / (points.length - 1) : iw;
  const h = hover !== null ? points[hover] : null;

  return (
    <div ref={ref} className="line-chart" onMouseLeave={() => setHover(null)}>
      <svg width={W} height={H} role="img" aria-label={`Biểu đồ ${labelA.toLowerCase()} và ${labelB.toLowerCase()} theo ngày`}>
        {[0, 1, 2, 3, 4].map((k) => {
          const v = (maxA / 4) * k;
          return <g key={k}><line x1={L} x2={W - R} y1={ya(v)} y2={ya(v)} className="grid" /><text x={L - 8} y={ya(v) + 4} textAnchor="end" className="axis">{formatAxis(v)}</text></g>;
        })}
        {hover !== null && <rect x={x(hover) - Math.min(28, step / 2)} y={T} width={Math.min(56, step)} height={ih} className="hover-band" />}
        <path d={monotonePath(points.map((p, i) => [x(i), yb(p.b)]))} className="line-b" />
        <path d={monotonePath(points.map((p, i) => [x(i), ya(p.a)]))} className="line-a" />
        {points.map((p, i) => i % every === 0 || i === points.length - 1
          ? <text key={p.title} x={x(i)} y={H - 8} textAnchor="middle" className="axis">{p.label}</text> : null)}
        {h && <circle cx={x(hover!)} cy={ya(h.a)} r={5} className="dot" />}
        {points.map((p, i) => (
          <rect key={`hit-${p.title}`} x={x(i) - step / 2} y={T} width={step} height={ih} fill="transparent"
            onMouseEnter={() => setHover(i)} onFocus={() => setHover(i)} tabIndex={-1} />
        ))}
      </svg>
      {h && (
        <div className="chart-tip" style={{ left: Math.min(Math.max(x(hover!), 70), W - 70), top: Math.max(ya(h.a) - 12, 0) }}>
          <small>{h.title}</small><b>{formatA(h.a)}</b><small>{h.b} đơn</small>
        </div>
      )}
    </div>
  );
}

/** Nửa vòng tròn: phần trăm đã đạt (tối đa vẽ 100%, chữ hiện số thật). */
export function Gauge({ percent, label }: { percent: number; label: string }) {
  const r = 80, cx = 100, cy = 96;
  const d = `M${cx - r},${cy} A${r},${r} 0 0 1 ${cx + r},${cy}`;
  const shown = Math.max(0, Math.min(100, percent));
  return (
    <svg viewBox="0 0 200 112" className="gauge" role="img" aria-label={label}>
      <path d={d} pathLength={100} className="gauge-track" />
      {shown > 0 && <path d={d} pathLength={100} className="gauge-value" strokeDasharray={`${shown} 100`} />}
      <text x={cx} y={cy - 18} textAnchor="middle" className="gauge-text">{Math.round(percent)}%</text>
    </svg>
  );
}

export const DONUT_COLORS = ["var(--dash-1)", "var(--dash-2)", "var(--dash-3)", "var(--dash-4)", "var(--dash-5)"];

/** Vòng tròn tỉ trọng; tổng ở giữa. */
export function Donut({ values, center, caption, label }: { values: number[]; center: string; caption: string; label: string }) {
  const total = values.reduce((a, b) => a + b, 0);
  let offset = 0;
  const gap = values.filter((v) => v > 0).length > 1 ? 1.2 : 0;
  return (
    <div className="donut">
      <svg viewBox="0 0 120 120" role="img" aria-label={label}>
        <circle cx={60} cy={60} r={46} className="donut-track" pathLength={100} />
        {total > 0 && values.map((v, i) => {
          const len = (v / total) * 100;
          const seg = <circle key={i} cx={60} cy={60} r={46} pathLength={100} className="donut-seg" stroke={DONUT_COLORS[i % DONUT_COLORS.length]}
            strokeDasharray={`${Math.max(0, len - gap)} ${100 - Math.max(0, len - gap)}`} strokeDashoffset={25 - offset} />;
          offset += len;
          return seg;
        })}
      </svg>
      <div className="donut-center"><small>{caption}</small><b>{center}</b></div>
    </div>
  );
}
