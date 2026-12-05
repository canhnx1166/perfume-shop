export default function Stars({ value, size = "sm" }: { value?: number | null; size?: "sm" | "lg" }) {
  const v = value ?? 0;
  return (
    <span className={`stars ${size}`} aria-label={value ? `${value} trên 5 sao` : "Chưa có đánh giá"}>
      <span className="stars-bg">★★★★★</span>
      <span className="stars-fg" style={{ width: `${(v / 5) * 100}%` }}>★★★★★</span>
    </span>
  );
}
