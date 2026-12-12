import Link from "@/components/Link";
import { compactNumber, type ShopInfo } from "@/lib/api";

function since(iso?: string) {
  if (!iso) return "–";
  const months = Math.max(0, Math.floor((Date.now() - new Date(iso).getTime()) / (30 * 86_400_000)));
  if (months >= 12) return `${Math.floor(months / 12)} năm trước`;
  return months > 0 ? `${months} tháng trước` : "Tháng này";
}

/** Khối thông tin shop dưới phần mua hàng (kiểu Shopee): logo, tên, nút xem shop và số liệu thật từ /api/v1/shop. */
export default function ShopCard({ shop, brand }: { shop: ShopInfo | null; brand: { name: string; slug: string } }) {
  return (
    <section className="panel shop-card" aria-label="Thông tin shop">
      <div className="shop-id">
        <span className="shop-avatar" aria-hidden>HL</span>
        <div>
          <p className="shop-name">Hương Lưu <span className="shop-badge">Chính hãng</span></p>
          <p className="muted small">Nước hoa chính hãng · Bản chiết đóng tại shop</p>
          <div className="shop-actions">
            <Link className="button outline btn-sm" href={`/tim-kiem?brand=${brand.slug}`}>Xem {brand.name}</Link>
            <Link className="button outline btn-sm" href="/tim-kiem">Xem shop</Link>
          </div>
        </div>
      </div>
      {shop && (
        <dl className="shop-stats">
          <div><dt>Đánh giá</dt><dd>{compactNumber(shop.ratingCount)}</dd></div>
          <div><dt>Điểm đánh giá</dt><dd>{shop.ratingAvg ? `${shop.ratingAvg}/5` : "–"}</dd></div>
          <div><dt>Sản phẩm</dt><dd>{compactNumber(shop.productCount)}</dd></div>
          <div><dt>Đã bán</dt><dd>{compactNumber(shop.soldCount)}</dd></div>
          <div><dt>Tham gia</dt><dd>{since(shop.joinedAt)}</dd></div>
        </dl>
      )}
    </section>
  );
}
