import Icon from "@/components/Icon";
import Link from "@/components/Link";
import Countdown from "./Countdown";
import { discountPercent, formatVnd, TYPE_LABEL, type FlashSale } from "@/lib/api";
import { imgSize } from "@/lib/img";

export default function FlashSaleSection({ sale }: { sale: FlashSale }) {
  return (
    <section className="panel flash">
      <div className="panel-head">
        <h2 className="flash-title"><Icon name="bolt" /> FLASH SALE</h2>
        <span className="muted small">Kết thúc sau</span>
        <Countdown to={sale.endsAt} />
        <Link href="/tim-kiem?flashSale=true" className="see-all">Xem tất cả <span className="arrow" aria-hidden>→</span></Link>
      </div>
      <div className="h-scroll">
        {sale.items.map((it) => {
          const pct = Math.min(100, Math.round((it.soldQty / it.quota) * 100));
          const soldOut = it.soldQty >= it.quota;
          return (
            <Link key={it.sku} href={`/nuoc-hoa/${it.brandSlug}/${it.productSlug}`} className="flash-card">
              <div className="thumb">
                {it.imageUrl ? <img src={imgSize(it.imageUrl, 600)} alt={it.productName} width={200} height={200} loading="lazy" />
                  : <span className="placeholder" aria-hidden>{it.brandName.slice(0, 1)}</span>}
                <span className="off-tag">-{discountPercent(it.salePrice, it.price)}%</span>
              </div>
              <p className="clamp-1 small">{it.brandName} {it.productName} · {TYPE_LABEL[it.variantType]} {it.volumeMl}ml</p>
              <p className="price">{formatVnd(it.salePrice)}</p>
              <div className="bar" aria-label={soldOut ? "Đã hết suất" : `Đã bán ${it.soldQty}/${it.quota}`}>
                <span style={{ width: `${Math.max(pct, 8)}%` }} />
                <em>{soldOut ? "ĐÃ HẾT" : pct >= 70 ? "SẮP HẾT" : `ĐÃ BÁN ${it.soldQty}`}</em>
              </div>
            </Link>
          );
        })}
      </div>
    </section>
  );
}
