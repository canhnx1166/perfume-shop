import Icon from "@/components/Icon";
import Link from "@/components/Link";
import Stars from "./Stars";
import { compactNumber, discountPercent, formatVnd, type ProductSummary } from "@/lib/api";
import { imgSize } from "@/lib/img";

export default function ProductCard({ p }: { p: ProductSummary }) {
  const off = discountPercent(p.minPrice, p.listMinPrice);
  return (
    <Link href={`/nuoc-hoa/${p.brandSlug}/${p.slug}`} className="card">
      <div className="thumb">
        {p.imageUrl
          ? <img src={imgSize(p.imageUrl, 600)} alt={p.imageAlt ?? p.name} width={400} height={400} loading="lazy" />
          : <span className="placeholder" aria-hidden>{p.brandName.slice(0, 1)}</span>}
        {off > 0 && <span className="off-tag">-{off}%</span>}
        {p.onFlashSale && <span className="flash-tag"><Icon name="bolt" /> Flash sale</span>}
        {!p.inStock && <span className="soldout">Hết hàng</span>}
      </div>
      <div className="card-body">
        <h3 className="clamp-2">{p.brandName} {p.name} {p.concentration}</h3>
        <div className="price-row">
          <span className="price">{formatVnd(p.minPrice)}</span>
          {off > 0 && <s className="muted small">{formatVnd(p.listMinPrice)}</s>}
        </div>
        <div className="meta-row">
          {p.ratingCount > 0 ? <Stars value={p.ratingAvg} /> : <span className="muted small">Chưa có đánh giá</span>}
          <span className="muted small">Đã bán {compactNumber(p.soldCount)}</span>
        </div>
      </div>
    </Link>
  );
}
