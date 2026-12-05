package vn.shop.perfume.promotion;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class PromotionQueries {
    private final JdbcClient jdbc;

    PromotionQueries(JdbcClient jdbc) { this.jdbc = jdbc; }

    public record FlashItemView(String sku, String productName, String productSlug, String brandName, String brandSlug,
                                int volumeMl, String variantType, String imageUrl, long price, long salePrice,
                                int quota, int soldQty) {}

    public record FlashSaleView(long id, String name, Instant startsAt, Instant endsAt, List<FlashItemView> items) {}

    /** Flash sale đang chạy (kết thúc sớm nhất trước). */
    public Optional<FlashSaleView> current() {
        return jdbc.sql("""
                SELECT id, name, starts_at, ends_at FROM flash_sales
                WHERE active AND now() >= starts_at AND now() < ends_at ORDER BY ends_at LIMIT 1
                """).query((rs, i) -> new FlashSaleView(rs.getLong(1), rs.getString(2), rs.getTimestamp(3).toInstant(),
                rs.getTimestamp(4).toInstant(), items(rs.getLong(1)))).optional();
    }

    public List<FlashSaleView> upcoming() {
        return jdbc.sql("""
                SELECT id, name, starts_at, ends_at FROM flash_sales
                WHERE active AND starts_at > now() ORDER BY starts_at LIMIT 3
                """).query((rs, i) -> new FlashSaleView(rs.getLong(1), rs.getString(2), rs.getTimestamp(3).toInstant(),
                rs.getTimestamp(4).toInstant(), items(rs.getLong(1)))).list();
    }

    List<FlashItemView> items(long flashSaleId) {
        return jdbc.sql("""
                SELECT v.sku, p.name, p.slug, b.name AS bname, b.slug AS bslug, v.volume_ml, v.type,
                       (SELECT url FROM product_images i WHERE i.product_id = p.id ORDER BY sort_order LIMIT 1) AS img,
                       v.price, fi.sale_price, fi.quota, fi.sold_qty
                FROM flash_sale_items fi JOIN product_variants v ON v.id = fi.variant_id
                JOIN products p ON p.id = v.product_id JOIN brands b ON b.id = p.brand_id
                WHERE fi.flash_sale_id = :id AND p.status = 'PUBLISHED' AND v.active
                ORDER BY (fi.sold_qty >= fi.quota), fi.sale_price::float / greatest(v.price, 1)
                """).param("id", flashSaleId).query((rs, i) -> new FlashItemView(rs.getString("sku"), rs.getString("name"),
                rs.getString("slug"), rs.getString("bname"), rs.getString("bslug"), rs.getInt("volume_ml"),
                rs.getString("type"), rs.getString("img"), rs.getLong("price"), rs.getLong("sale_price"),
                rs.getInt("quota"), rs.getInt("sold_qty"))).list();
    }

    public record PublicCoupon(String code, String description, String type, long value, long minSubtotal,
                               Long maxDiscount, Instant endsAt) {}

    /** Mã đang hiệu lực để hiện ở trang chủ / checkout. */
    public List<PublicCoupon> activeCoupons() {
        return jdbc.sql("""
                SELECT code, description, type, value, min_subtotal, max_discount, ends_at FROM coupons
                WHERE active AND now() >= starts_at AND (ends_at IS NULL OR now() < ends_at)
                  AND (usage_limit IS NULL OR used_count < usage_limit)
                ORDER BY min_subtotal
                """).query((rs, i) -> new PublicCoupon(rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4),
                rs.getLong(5), rs.getObject(6, Long.class), PromotionService.toInstant(rs.getTimestamp(7)))).list();
    }
}
