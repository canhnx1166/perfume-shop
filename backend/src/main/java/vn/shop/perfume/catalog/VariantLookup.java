package vn.shop.perfume.catalog;

import java.util.Collection;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** API công khai cho module khác (order, cart) lấy thông tin biến thể. */
@Service
public class VariantLookup {
    private final JdbcClient jdbc;

    VariantLookup(JdbcClient jdbc) { this.jdbc = jdbc; }

    /**
     * price = giá thường; flashPrice/flashItemId có giá trị khi biến thể đang trong flash sale còn suất.
     * Giá cuối cùng khi đặt đơn do module order quyết định (phải giành được suất flash sale).
     */
    public record VariantSnapshot(long variantId, long productId, String sku, String productName, String productSlug,
                                  String brandName, String brandSlug, int volumeMl, VariantType type, long price,
                                  long costPrice, int available, boolean sellable, String imageUrl,
                                  Long flashItemId, Long flashPrice) {
        public long effectivePrice() { return flashPrice != null ? flashPrice : price; }

        public String displayName() {
            String t = switch (type) { case DECANT -> " (chiết)"; case TESTER -> " (tester)"; default -> ""; };
            return brandName + " " + productName + " " + volumeMl + "ml" + t;
        }

        public String variantLabel() {
            String t = switch (type) { case DECANT -> "Chiết "; case TESTER -> "Tester "; default -> ""; };
            return t + volumeMl + "ml";
        }
    }

    private static final String BASE = """
            SELECT v.id, p.id AS pid, v.sku, p.name, p.slug, b.name AS bname, b.slug AS bslug, v.volume_ml, v.type,
                   v.price, v.cost_price, greatest(v.stock_qty - v.reserved_qty, 0) AS available,
                   (v.active AND p.status = 'PUBLISHED') AS sellable,
                   (SELECT url FROM product_images i WHERE i.product_id = p.id ORDER BY sort_order LIMIT 1) AS image_url,
                   af.id AS flash_id, af.sale_price
            FROM product_variants v JOIN products p ON p.id = v.product_id JOIN brands b ON b.id = p.brand_id
            LEFT JOIN active_flash_items af ON af.variant_id = v.id
            """;

    public List<VariantSnapshot> bySkus(Collection<String> skus) {
        if (skus.isEmpty()) return List.of();
        return jdbc.sql(BASE + " WHERE v.sku IN (:skus)").param("skus", skus).query(this::map).list();
    }

    public List<VariantSnapshot> byIds(Collection<Long> ids) {
        if (ids.isEmpty()) return List.of();
        return jdbc.sql(BASE + " WHERE v.id IN (:ids)").param("ids", ids).query(this::map).list();
    }

    private VariantSnapshot map(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new VariantSnapshot(rs.getLong("id"), rs.getLong("pid"), rs.getString("sku"), rs.getString("name"),
                rs.getString("slug"), rs.getString("bname"), rs.getString("bslug"), rs.getInt("volume_ml"),
                VariantType.valueOf(rs.getString("type")), rs.getLong("price"), rs.getLong("cost_price"),
                rs.getInt("available"), rs.getBoolean("sellable"), rs.getString("image_url"),
                rs.getObject("flash_id", Long.class), rs.getObject("sale_price", Long.class));
    }
}
