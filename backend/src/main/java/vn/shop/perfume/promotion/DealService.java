package vn.shop.perfume.promotion;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.shop.perfume.shared.ApiException;
import vn.shop.perfume.shared.AuditLogger;

/** Mua kèm deal sốc (ADD_ON) và combo (COMBO): tính giá cho module order, hiển thị cho khách, quản trị. */
@Service
@Transactional(readOnly = true)
public class DealService {
    private final JdbcClient jdbc;
    private final AuditLogger audit;

    DealService(JdbcClient jdbc, AuditLogger audit) { this.jdbc = jdbc; this.audit = audit; }

    // ================= Tính giá (module order gọi) =================
    /** price = giá thường của biến thể. */
    public record Line(long variantId, int qty, long price) {}

    /** units sản phẩm đầu của biến thể được mua với unitPrice, phần còn lại giá thường. */
    public record DealPrice(long dealId, String dealName, long unitPrice, int units) {}

    public Map<Long, DealPrice> priceFor(Collection<Line> lines) {
        if (lines.isEmpty()) return Map.of();
        List<DealPricer.Row> rows = jdbc.sql("""
                SELECT d.id, d.name, d.type, coalesce(d.min_qty, 0), coalesce(d.percent, 0), coalesce(d.max_per_main, 0),
                       i.variant_id, i.role, i.deal_price
                FROM active_deals d JOIN deal_items i ON i.deal_id = d.id
                WHERE i.variant_id IN (:ids)
                """).param("ids", lines.stream().map(Line::variantId).toList())
                .query((rs, n) -> new DealPricer.Row(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getInt(4), rs.getInt(5),
                        rs.getInt(6), rs.getLong(7), rs.getString(8), rs.getObject(9, Long.class))).list();
        return DealPricer.allocate(rows, lines);
    }

    // ================= Hiển thị =================
    /** currentPrice = giá đang bán (đã tính flash sale). */
    public record DealItemView(String role, String sku, String productName, String productSlug, String brandName, String brandSlug,
                               int volumeMl, String variantType, String imageUrl, long price, long currentPrice,
                               Long dealPrice, int available) {}

    public record DealView(long id, String name, String type, Integer minQty, Integer percent, Integer maxPerMain,
                           Instant startsAt, Instant endsAt, boolean active, List<DealItemView> items) {}

    /** Deal đang chạy mà sản phẩm này là sản phẩm chính hoặc nằm trong combo. */
    public List<DealView> forProduct(String slug) {
        return views("""
                SELECT * FROM active_deals d WHERE EXISTS (
                    SELECT 1 FROM deal_items i JOIN product_variants v ON v.id = i.variant_id JOIN products p ON p.id = v.product_id
                    WHERE i.deal_id = d.id AND i.role <> 'ADD_ON' AND p.slug = :slug AND p.status = 'PUBLISHED' AND v.active)
                ORDER BY d.type, d.id DESC LIMIT 5
                """, Map.of("slug", slug), true);
    }

    public List<DealView> list() {
        return views("SELECT * FROM deals ORDER BY id DESC LIMIT 50", Map.of(), false);
    }

    private List<DealView> views(String sql, Map<String, ?> params, boolean sellableOnly) {
        List<DealView> deals = jdbc.sql(sql).params(params).query((rs, n) -> new DealView(rs.getLong("id"), rs.getString("name"),
                rs.getString("type"), rs.getObject("min_qty", Integer.class), rs.getObject("percent", Integer.class),
                rs.getObject("max_per_main", Integer.class), rs.getTimestamp("starts_at").toInstant(),
                PromotionService.toInstant(rs.getTimestamp("ends_at")), rs.getBoolean("active"), List.of())).list();
        if (deals.isEmpty()) return deals;
        record Owned(long dealId, DealItemView item) {}
        Map<Long, List<DealItemView>> items = jdbc.sql("""
                SELECT i.deal_id, i.role, i.deal_price, v.sku, p.name, p.slug, b.name AS bname, b.slug AS bslug, v.volume_ml, v.type,
                       (SELECT url FROM product_images im WHERE im.product_id = p.id ORDER BY sort_order LIMIT 1) AS img,
                       v.price, coalesce(af.sale_price, v.price) AS current_price,
                       greatest(v.stock_qty - v.reserved_qty, 0) AS available
                FROM deal_items i JOIN product_variants v ON v.id = i.variant_id
                JOIN products p ON p.id = v.product_id JOIN brands b ON b.id = p.brand_id
                LEFT JOIN active_flash_items af ON af.variant_id = v.id
                WHERE i.deal_id IN (:ids) AND (NOT :sellable OR (v.active AND p.status = 'PUBLISHED'))
                ORDER BY i.id
                """).param("ids", deals.stream().map(DealView::id).toList()).param("sellable", sellableOnly)
                .query((rs, n) -> new Owned(rs.getLong("deal_id"), new DealItemView(rs.getString("role"), rs.getString("sku"),
                        rs.getString("name"), rs.getString("slug"), rs.getString("bname"), rs.getString("bslug"),
                        rs.getInt("volume_ml"), rs.getString("type"), rs.getString("img"), rs.getLong("price"),
                        rs.getLong("current_price"), rs.getObject("deal_price", Long.class), rs.getInt("available")))).list()
                .stream().collect(Collectors.groupingBy(Owned::dealId, Collectors.mapping(Owned::item, Collectors.toList())));
        return deals.stream().map(d -> new DealView(d.id(), d.name(), d.type(), d.minQty(), d.percent(), d.maxPerMain(),
                d.startsAt(), d.endsAt(), d.active(), items.getOrDefault(d.id(), List.of()))).toList();
    }

    // ================= Quản trị =================
    public record DealItemRequest(@NotBlank String sku, @NotNull @Pattern(regexp = "MAIN|ADD_ON|COMBO") String role,
                                  @PositiveOrZero Long dealPrice) {}

    public record DealRequest(@NotBlank @Size(max = 120) String name, @NotNull @Pattern(regexp = "ADD_ON|COMBO") String type,
                              @Min(2) @Max(10) Integer minQty, @Min(1) @Max(90) Integer percent,
                              @Min(1) @Max(10) Integer maxPerMain, Instant startsAt, Instant endsAt,
                              @NotEmpty @Size(max = 50) List<@NotNull @Valid DealItemRequest> items) {}

    @Transactional
    public long create(DealRequest r) {
        boolean combo = "COMBO".equals(r.type());
        check(r, combo);
        Instant from = r.startsAt() == null ? Instant.now() : r.startsAt();
        if (r.endsAt() != null && !r.endsAt().isAfter(from)) {
            throw ApiException.badRequest("Thời gian kết thúc phải sau thời gian bắt đầu");
        }
        long id = jdbc.sql("""
                INSERT INTO deals(name, type, min_qty, percent, max_per_main, starts_at, ends_at)
                VALUES (:n, :t, :min, :pct, :max, :s, :e) RETURNING id
                """).param("n", r.name().trim()).param("t", r.type()).param("min", combo ? r.minQty() : null)
                .param("pct", combo ? r.percent() : null)
                .param("max", combo ? null : r.maxPerMain() == null ? 1 : r.maxPerMain())
                .param("s", Timestamp.from(from)).param("e", r.endsAt() == null ? null : Timestamp.from(r.endsAt()))
                .query(Long.class).single();
        for (DealItemRequest it : r.items()) {
            String sku = sku(it);
            record Variant(long id, long price) {}
            Variant v = jdbc.sql("SELECT id, price FROM product_variants WHERE sku = :s").param("s", sku)
                    .query((rs, n) -> new Variant(rs.getLong(1), rs.getLong(2))).optional()
                    .orElseThrow(() -> ApiException.notFound("SKU " + sku));
            boolean addOn = "ADD_ON".equals(it.role());
            if (addOn && it.dealPrice() >= v.price()) {
                throw ApiException.badRequest("Giá mua kèm của " + sku + " phải thấp hơn giá thường");
            }
            jdbc.sql("INSERT INTO deal_items(deal_id, variant_id, role, deal_price) VALUES (:d, :v, :r, :p)")
                    .param("d", id).param("v", v.id()).param("r", it.role()).param("p", addOn ? it.dealPrice() : null).update();
        }
        audit.log("CREATE", "deal", id, null);
        return id;
    }

    private static void check(DealRequest r, boolean combo) {
        Set<String> skus = new HashSet<>();
        for (DealItemRequest it : r.items()) {
            if (!skus.add(sku(it))) throw ApiException.badRequest("SKU " + sku(it) + " bị lặp trong deal");
            if (combo != "COMBO".equals(it.role())) throw ApiException.badRequest("Vai trò của " + sku(it) + " không hợp loại deal");
            if ("ADD_ON".equals(it.role()) && it.dealPrice() == null) throw ApiException.badRequest("Thiếu giá mua kèm của " + sku(it));
        }
        if (combo) {
            if (r.minQty() == null || r.percent() == null) throw ApiException.badRequest("Combo cần số lượng tối thiểu và % giảm");
        } else if (r.items().stream().noneMatch(i -> "MAIN".equals(i.role())) || r.items().stream().noneMatch(i -> "ADD_ON".equals(i.role()))) {
            throw ApiException.badRequest("Deal mua kèm cần ít nhất một sản phẩm chính và một sản phẩm kèm");
        }
    }

    private static String sku(DealItemRequest it) { return it.sku().trim().toUpperCase(); }

    @Transactional
    public void setActive(long id, boolean active) {
        if (jdbc.sql("UPDATE deals SET active = :a WHERE id = :id").param("a", active).param("id", id).update() != 1) {
            throw ApiException.notFound("Deal " + id);
        }
        audit.log(active ? "ACTIVATE" : "DEACTIVATE", "deal", id, null);
    }
}
