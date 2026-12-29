import Link from "@/components/Link";
import { Fragment, useEffect, useState } from "react";
import { Navigate, useParams } from "react-router";
import AddToCart from "@/components/AddToCart";
import Gallery from "@/components/Gallery";
import ProductCard from "@/components/ProductCard";
import Reviews from "@/components/Reviews";
import Seo from "@/components/Seo";
import Stars from "@/components/Stars";
import WishButton from "@/components/WishButton";
import DealBox from "@/components/pdp/DealBox";
import SectionTabs from "@/components/pdp/SectionTabs";
import ShopCard from "@/components/pdp/ShopCard";
import Icon from "@/components/Icon";
import { imgSize } from "@/lib/img";
import "@/styles/product.css";
import { useApi } from "@/lib/useApi";
import { compactNumber, formatVnd, GENDER_LABEL, SITE_URL, type Page, type ProductDetail, type ProductSummary, type PublicCoupon, type ShopInfo } from "@/lib/api";
import NotFoundPage from "./NotFoundPage";
import { track } from "@/lib/track";

export default function ProductPage() {
  const { brand, slug } = useParams<{ brand: string; slug: string }>();
  // Slug cũ: backend trả 301 tới slug mới, fetch tự đi theo nên p.slug là slug mới
  const r = useApi<ProductDetail>(`/products/${encodeURIComponent(slug!)}`);
  const p = r.data;
  const related = useApi<ProductSummary[]>(p ? `/products/${encodeURIComponent(p.slug)}/related?limit=12` : null);
  const sameBrand = useApi<Page<ProductSummary>>(p ? `/products?brand=${encodeURIComponent(p.brand.slug)}&size=7&sort=best_selling` : null);
  const top = useApi<Page<ProductSummary>>(p ? `/products?sort=best_selling&size=6` : null);
  const shop = useApi<ShopInfo>("/shop").data ?? null;
  const coupons = useApi<PublicCoupon[]>("/coupons").data ?? [];
  const [reviewCount, setReviewCount] = useState<number | null>(null);
  const [copied, setCopied] = useState(false);
  useEffect(() => { if (copied) { const t = setTimeout(() => setCopied(false), 2000); return () => clearTimeout(t); } }, [copied]);
  // phễu chuyển đổi ở trang Tổng quan quản trị
  useEffect(() => { if (p?.slug) track("PRODUCT_VIEW", { productSlug: p.slug }); }, [p?.slug]);

  if (r.loading) return <p className="muted">Đang tải…</p>;
  if (!p) {
    if (r.status === 404) return <NotFoundPage />;
    return <div className="panel center"><h1>Không tải được sản phẩm</h1><p>API có đang chạy không? Thử tải lại trang.</p></div>;
  }
  const path = `/nuoc-hoa/${p.brand.slug}/${p.slug}`;
  if (p.slug !== slug || p.brand.slug !== brand) return <Navigate to={path} replace />;

  const title = p.seoTitle ?? `${p.brand.name} ${p.name} ${p.concentration}`;
  const description = p.seoDescription ?? p.description?.slice(0, 160);
  const url = `${SITE_URL}/nuoc-hoa/${p.brand.slug}/${p.slug}`;
  // JSON-LD Product: giá/tồn kho thật; aggregateRating chỉ khi có đánh giá thật từ khách đã mua
  const jsonLd = [
    {
      "@context": "https://schema.org", "@type": "Product",
      name: `${p.brand.name} ${p.name} ${p.concentration}`, brand: { "@type": "Brand", name: p.brand.name },
      description: p.description, image: p.images.map((i) => new URL(i.url, SITE_URL).toString()), sku: p.variants[0]?.sku,
      ...(p.ratingCount > 0 ? { aggregateRating: { "@type": "AggregateRating", ratingValue: p.ratingAvg, reviewCount: p.ratingCount } } : {}),
      offers: p.variants.map((v) => ({
        "@type": "Offer", sku: v.sku, name: `${v.volumeMl}ml`, price: v.flashPrice ?? v.price, priceCurrency: "VND",
        availability: v.available > 0 ? "https://schema.org/InStock" : "https://schema.org/OutOfStock", url,
      })),
    },
    {
      "@context": "https://schema.org", "@type": "BreadcrumbList",
      itemListElement: [
        { "@type": "ListItem", position: 1, name: "Trang chủ", item: SITE_URL },
        { "@type": "ListItem", position: 2, name: p.brand.name, item: `${SITE_URL}/tim-kiem?brand=${p.brand.slug}` },
        { "@type": "ListItem", position: 3, name: p.name, item: url },
      ],
    },
  ];
  const layers = { TOP: "Hương đầu", MIDDLE: "Hương giữa", BASE: "Hương cuối" } as const;

  const others = (sameBrand.data?.content ?? []).filter((x) => x.slug !== p.slug).slice(0, 6);
  const tops = (top.data?.content ?? []).filter((x) => x.slug !== p.slug).slice(0, 5);
  const fullTitle = `${p.brand.name} ${p.name} ${p.concentration}`;
  const share = (where: "facebook" | "messenger" | "copy") => {
    const u = encodeURIComponent(url);
    if (where === "facebook") window.open(`https://www.facebook.com/sharer/sharer.php?u=${u}`, "_blank", "noopener,width=600,height=500");
    else if (where === "messenger") window.open(`https://www.facebook.com/dialog/send?link=${u}&redirect_uri=${u}`, "_blank", "noopener,width=600,height=500");
    else navigator.clipboard?.writeText(url).then(() => setCopied(true)).catch(() => {});
  };
  const ratingCount = reviewCount ?? p.ratingCount;

  return (
    <div className="product-page pdp" key={p.slug}>
      <Seo title={title} description={description} canonical={path} image={p.images[0]?.url} />
      <nav className="breadcrumb small" aria-label="Breadcrumb">
        <Link href="/">Trang chủ</Link> ›{" "}
        {p.categorySlug && <><Link href={`/tim-kiem?category=${p.categorySlug}`}>{p.categoryName}</Link> › </>}
        <Link href={`/tim-kiem?brand=${p.brand.slug}`}>{p.brand.name}</Link> › <span>{p.name}</span>
      </nav>
      <article className="panel product">
        <div className="gallery">
          {p.images.length > 0
            ? <Gallery images={p.images} title={fullTitle} />
            : <div className="thumb big"><span className="placeholder" aria-hidden>{p.brand.name.slice(0, 1)}</span><small>Chưa có ảnh sản phẩm</small></div>}
          <div className="share-row">
            <span className="small">Chia sẻ:</span>
            <button type="button" className="share-btn fb" onClick={() => share("facebook")} aria-label="Chia sẻ Facebook">f</button>
            <button type="button" className="share-btn ms" onClick={() => share("messenger")} aria-label="Gửi qua Messenger">m</button>
            <button type="button" className="share-btn cp" onClick={() => share("copy")} aria-label="Sao chép liên kết">🔗</button>
            {copied && <span className="ok small">Đã sao chép</span>}
            <span className="grow" />
            <WishButton slug={p.slug} />
          </div>
        </div>
        <div className="info">
          <h1>{p.soldCount >= 100 && <span className="fav-badge">Bán chạy</span>}{p.brand.name} {p.name} <small>{p.concentration}</small></h1>
          <div className="stat-row">
            {ratingCount > 0
              ? <a href="#danh-gia" className="stat"><b className="accent u">{p.ratingAvg}</b><Stars value={p.ratingAvg} /></a>
              : <span className="stat muted">Chưa có đánh giá</span>}
            <a href="#danh-gia" className="stat"><b className="u">{compactNumber(ratingCount)}</b> Đánh giá</a>
            <span className="stat"><b>{compactNumber(p.soldCount)}</b> Đã bán</span>
          </div>
          <AddToCart variants={p.variants} coupons={coupons} shop={shop} />
        </div>
      </article>

      <DealBox slug={p.slug} />

      <ShopCard shop={shop} brand={p.brand} />

      <div className="pdp-body">
        <div className="pdp-main">
          <SectionTabs tabs={[
            { id: "chi-tiet", label: "Chi tiết sản phẩm" },
            { id: "mo-ta", label: "Mô tả sản phẩm" },
            { id: "danh-gia", label: `Đánh giá (${compactNumber(ratingCount)})` },
          ]} />
          <section className="panel pdp-section" id="chi-tiet">
            <h2 className="pdp-h">Chi tiết sản phẩm</h2>
            <dl className="spec">
              <dt>Danh mục</dt>
              <dd className="crumbs">
                <Link href="/">Hương Lưu</Link> ›{" "}
                {p.categorySlug && <><Link href={`/tim-kiem?category=${p.categorySlug}`}>{p.categoryName}</Link> › </>}
                <Link href={`/tim-kiem?brand=${p.brand.slug}`}>{p.brand.name}</Link>
              </dd>
              <dt>Thương hiệu</dt><dd><Link href={`/tim-kiem?brand=${p.brand.slug}`}>{p.brand.name}</Link>{p.brand.country ? ` (${p.brand.country})` : ""}</dd>
              <dt>Nồng độ</dt><dd>{p.concentration}</dd>
              <dt>Giới tính</dt><dd>{GENDER_LABEL[p.gender]}</dd>
              <dt>Dung tích</dt><dd>{p.variants.map((v) => `${v.volumeMl}ml`).filter((x, i, a) => a.indexOf(x) === i).join(", ")}</dd>
              {p.launchYear && <><dt>Năm ra mắt</dt><dd>{p.launchYear}</dd></>}
              {p.perfumer && <><dt>Nhà pha chế</dt><dd>{p.perfumer}</dd></>}
              {(["TOP", "MIDDLE", "BASE"] as const).map((layer) => {
                const ns = p.notes.filter((n) => n.layer === layer);
                return ns.length ? (
                  <Fragment key={layer}>
                    <dt>{layers[layer]}</dt>
                    <dd>{ns.map((n, i) => <span key={n.slug}>{i > 0 && ", "}<Link href={`/tim-kiem?note=${n.slug}`}>{n.name}</Link></span>)}</dd>
                  </Fragment>
                ) : null;
              })}
              <dt>Kho</dt><dd>{p.variants.reduce((s, v) => s + Math.max(0, v.available), 0)}</dd>
            </dl>
          </section>
          <section className="panel pdp-section" id="mo-ta">
            <h2 className="pdp-h">Mô tả sản phẩm</h2>
            {p.description ? <p className="description">{p.description}</p> : <p className="muted">Shop chưa thêm mô tả.</p>}
          </section>
          <Reviews slug={p.slug} onSummary={(s) => setReviewCount(s.count)} />
        </div>

        {tops.length > 0 && (
          <aside className="pdp-side">
            <div className="panel">
              <h3 className="side-h">Top sản phẩm nổi bật</h3>
              <ul className="top-list">
                {tops.map((x) => (
                  <li key={x.slug}>
                    <Link href={`/nuoc-hoa/${x.brandSlug}/${x.slug}`}>
                      <span className="top-thumb">
                        {x.imageUrl ? <img src={imgSize(x.imageUrl, 600)} alt={x.imageAlt ?? x.name} width={200} height={200} loading="lazy" />
                          : <span className="placeholder" aria-hidden>{x.brandName.slice(0, 1)}</span>}
                      </span>
                      <span className="clamp-2 small">{x.brandName} {x.name} {x.concentration}</span>
                      <span className="price">{formatVnd(x.minPrice)}</span>
                      <span className="muted small">Đã bán {compactNumber(x.soldCount)}</span>
                    </Link>
                  </li>
                ))}
              </ul>
            </div>
          </aside>
        )}
      </div>

      {others.length > 0 && (
        <section className="panel">
          <div className="panel-head">
            <h2>Các sản phẩm khác của {p.brand.name}</h2>
            <span className="grow" />
            <Link href={`/tim-kiem?brand=${p.brand.slug}`} className="small see-more">Xem tất cả <Icon name="external" /></Link>
          </div>
          <div className="grid six">{others.map((x) => <ProductCard key={x.slug} p={x} />)}</div>
        </section>
      )}

      {related.data && related.data.length > 0 && (
        <section className="panel">
          <h2>Có thể bạn cũng thích</h2>
          <div className="grid six">{related.data.map((x) => <ProductCard key={x.slug} p={x} />)}</div>
        </section>
      )}
      <script type="application/ld+json" dangerouslySetInnerHTML={{ __html: JSON.stringify(jsonLd).replace(/</g, "\\u003c") }} />
    </div>
  );
}
