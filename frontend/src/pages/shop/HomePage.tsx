import Link from "@/components/Link";
import Icon from "@/components/Icon";
import BannerCarousel from "@/components/BannerCarousel";
import FlashSaleSection from "@/components/FlashSaleSection";
import ProductCard from "@/components/ProductCard";
import { useApi } from "@/lib/useApi";
import { formatVnd, type Banner, type Brand, type Category, type FlashSale, type Page, type ProductSummary, type PublicCoupon } from "@/lib/api";

export default function Home() {
  const banners = useApi<Banner[]>("/banners");
  const flash = useApi<FlashSale>("/flash-sales/current");
  const coupons = useApi<PublicCoupon[]>("/coupons");
  const cats = useApi<Category[]>("/categories");
  const brands = useApi<Brand[]>("/brands");
  const best = useApi<Page<ProductSummary>>("/products?sort=best_selling&size=6");
  const fresh = useApi<Page<ProductSummary>>("/products?sort=newest&size=24");

  if (fresh.loading) return <p className="muted">Đang tải…</p>;
  if (!fresh.data) {
    return <div className="panel center"><h1>Không kết nối được API</h1><p>Hãy chạy backend ở cổng 8080 rồi tải lại trang.</p></div>;
  }

  return (
    <div className="home">
      <div className="hero">
        <BannerCarousel banners={banners.data ?? []} />
        <div className="hero-side">
          <Link href="/tim-kiem?type=DECANT" className="mini-banner a"><b>Chiết 10ml</b><span>Thử trước khi mua full</span></Link>
          <Link href="/tim-kiem?sort=best_selling" className="mini-banner b"><b>Bán chạy</b><span>Được chọn nhiều nhất</span></Link>
        </div>
      </div>

      {coupons.data && coupons.data.length > 0 && (
        <div className="coupon-strip">
          {coupons.data.map((c) => (
            <div key={c.code} className="coupon">
              <div className="coupon-left">{c.type === "PERCENT" ? `${c.value}%` : formatVnd(c.value)}</div>
              <div className="coupon-right">
                <b>{c.code}</b>
                <span className="small">{c.description ?? `Đơn từ ${formatVnd(c.minSubtotal)}`}</span>
              </div>
            </div>
          ))}
        </div>
      )}

      <section className="panel">
        <h2 className="section-title">Danh mục</h2>
        <div className="cat-grid">
          {cats.data?.map((c) => (
            <Link key={c.slug} href={`/tim-kiem?category=${c.slug}`} className="cat"><span className="cat-icon"><Icon name="sparkle" /></span>{c.name}</Link>
          ))}
          <Link href="/tim-kiem?type=DECANT" className="cat"><span className="cat-icon"><Icon name="drop" /></span>Bản chiết</Link>
          <Link href="/tim-kiem?gender=MALE" className="cat"><span className="cat-icon"><Icon name="male" /></span>Cho nam</Link>
          <Link href="/tim-kiem?gender=FEMALE" className="cat"><span className="cat-icon"><Icon name="female" /></span>Cho nữ</Link>
        </div>
      </section>

      {flash.data && flash.data.items.length > 0 && <FlashSaleSection sale={flash.data} />}

      <section className="panel">
        <h2 className="section-title">Thương hiệu</h2>
        <div className="brand-grid">
          {brands.data?.map((b) => <Link key={b.slug} href={`/tim-kiem?brand=${b.slug}`} className="brand-chip">{b.name}</Link>)}
        </div>
      </section>

      {best.data && best.data.content.length > 0 && (
        <section className="panel">
          <div className="panel-head"><h2 className="section-title">Bán chạy</h2><Link href="/tim-kiem?sort=best_selling" className="see-all">Xem tất cả <span className="arrow" aria-hidden>→</span></Link></div>
          <div className="grid six">{best.data.content.map((p) => <ProductCard key={p.slug} p={p} />)}</div>
        </section>
      )}

      <section>
        <h2 className="sticky-title">Gợi ý hôm nay</h2>
        <div className="grid six">{fresh.data.content.map((p) => <ProductCard key={p.slug} p={p} />)}</div>
        {fresh.data.totalPages > 1 && <div className="center"><Link className="button outline" href="/tim-kiem?sort=newest&page=1">Xem thêm <span className="arrow" aria-hidden>→</span></Link></div>}
      </section>
    </div>
  );
}
