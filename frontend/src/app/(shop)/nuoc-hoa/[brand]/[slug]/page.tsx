import type { Metadata } from "next";
import Link from "next/link";
import { Fragment } from "react";
import { notFound, permanentRedirect } from "next/navigation";
import AddToCart from "@/components/AddToCart";
import Gallery from "@/components/Gallery";
import ProductCard from "@/components/ProductCard";
import Reviews from "@/components/Reviews";
import Stars from "@/components/Stars";
import WishButton from "@/components/WishButton";
import { compactNumber, GENDER_LABEL, SITE_URL, serverGet, type ProductDetail, type ProductSummary } from "@/lib/api";

type Params = Promise<{ brand: string; slug: string }>;

const load = (slug: string) => serverGet<ProductDetail>(`/products/${encodeURIComponent(slug)}`, 30);

export async function generateMetadata({ params }: { params: Params }): Promise<Metadata> {
  const { slug } = await params;
  const r = await load(slug);
  if (!r.data) return {};
  const p = r.data;
  const title = p.seoTitle ?? `${p.brand.name} ${p.name} ${p.concentration}`;
  const description = p.seoDescription ?? p.description?.slice(0, 160);
  const path = `/nuoc-hoa/${p.brand.slug}/${p.slug}`;
  return {
    title, description, alternates: { canonical: path },
    openGraph: { title, description, url: path, type: "website", images: p.images.slice(0, 1).map((i) => ({ url: i.url, alt: i.altText })) },
    twitter: { card: "summary_large_image", title, description },
  };
}

export default async function ProductPage({ params }: { params: Params }) {
  const { brand, slug } = await params;
  const r = await load(slug);
  if (r.status === 301 && r.location) {
    const moved = await load(r.location);
    permanentRedirect(`/nuoc-hoa/${moved.data?.brand.slug ?? brand}/${r.location}`);
  }
  if (!r.data) notFound();
  const p = r.data;
  if (p.brand.slug !== brand) permanentRedirect(`/nuoc-hoa/${p.brand.slug}/${p.slug}`);
  const related = await serverGet<ProductSummary[]>(`/products/${encodeURIComponent(slug)}/related?limit=6`, 120);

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

  return (
    <div className="product-page">
      <nav className="breadcrumb small" aria-label="Breadcrumb">
        <Link href="/">Trang chủ</Link> ›{" "}
        {p.categorySlug && <><Link href={`/tim-kiem?category=${p.categorySlug}`}>{p.categoryName}</Link> › </>}
        <Link href={`/tim-kiem?brand=${p.brand.slug}`}>{p.brand.name}</Link> › <span>{p.name}</span>
      </nav>
      <article className="panel product">
        <div className="gallery">
          {p.images.length > 0
            ? <Gallery images={p.images} />
            : <div className="thumb big"><span className="placeholder" aria-hidden>{p.brand.name.slice(0, 1)}</span><small>Chưa có ảnh sản phẩm</small></div>}
          <WishButton slug={p.slug} />
        </div>
        <div className="info">
          <h1>{p.brand.name} {p.name} <small>{p.concentration}</small></h1>
          <div className="stat-row">
            {p.ratingCount > 0
              ? <a href="#danh-gia" className="stat"><b className="accent">{p.ratingAvg}</b><Stars value={p.ratingAvg} /></a>
              : <span className="stat muted">Chưa có đánh giá</span>}
            <a href="#danh-gia" className="stat"><b>{p.ratingCount}</b> Đánh giá</a>
            <span className="stat"><b>{compactNumber(p.soldCount)}</b> Đã bán</span>
          </div>
          <AddToCart variants={p.variants} />
          <ul className="assurance small">
            <li>✓ Chính hãng, có hóa đơn nhập</li><li>✓ Kiểm tra hàng trước khi thanh toán (COD)</li><li>✓ Miễn phí giao từ 1.000.000₫</li>
          </ul>
        </div>
      </article>

      <section className="panel">
        <h2>Chi tiết sản phẩm</h2>
        <dl className="spec">
          <dt>Thương hiệu</dt><dd><Link href={`/tim-kiem?brand=${p.brand.slug}`}>{p.brand.name}</Link>{p.brand.country ? ` (${p.brand.country})` : ""}</dd>
          <dt>Nồng độ</dt><dd>{p.concentration}</dd>
          <dt>Giới tính</dt><dd>{GENDER_LABEL[p.gender]}</dd>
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
        </dl>
        {p.description && <><h2>Mô tả</h2><p className="description">{p.description}</p></>}
      </section>

      <Reviews slug={p.slug} />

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
