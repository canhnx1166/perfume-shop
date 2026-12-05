package vn.shop.perfume.promotion;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.shop.perfume.shared.ApiException;
import vn.shop.perfume.shared.AuditLogger;

@Service
@Transactional
public class PromotionAdminService {
    private final JdbcClient jdbc;
    private final PromotionQueries queries;
    private final AuditLogger audit;

    PromotionAdminService(JdbcClient jdbc, PromotionQueries queries, AuditLogger audit) {
        this.jdbc = jdbc; this.queries = queries; this.audit = audit;
    }

    public record CouponRequest(@NotBlank @Size(max = 40) @Pattern(regexp = "[A-Za-z0-9_-]+") String code,
                                @Size(max = 200) String description,
                                @NotNull @Pattern(regexp = "PERCENT|FIXED") String type,
                                @Positive long value,
                                @PositiveOrZero Long minSubtotal,
                                @Positive Long maxDiscount,
                                Instant startsAt, Instant endsAt,
                                @Positive Integer usageLimit,
                                Boolean oncePerCustomer,
                                Boolean active) {}

    public record CouponView(long id, String code, String description, String type, long value, long minSubtotal,
                             Long maxDiscount, Instant startsAt, Instant endsAt, Integer usageLimit, int usedCount,
                             boolean oncePerCustomer, boolean active) {}

    @Transactional(readOnly = true)
    public List<CouponView> listCoupons() {
        return jdbc.sql("SELECT * FROM coupons ORDER BY id DESC").query((rs, i) -> new CouponView(rs.getLong("id"),
                rs.getString("code"), rs.getString("description"), rs.getString("type"), rs.getLong("value"),
                rs.getLong("min_subtotal"), rs.getObject("max_discount", Long.class), rs.getTimestamp("starts_at").toInstant(),
                PromotionService.toInstant(rs.getTimestamp("ends_at")), rs.getObject("usage_limit", Integer.class),
                rs.getInt("used_count"), rs.getBoolean("once_per_customer"), rs.getBoolean("active"))).list();
    }

    public void createCoupon(CouponRequest r) {
        check(r);
        jdbc.sql("""
                INSERT INTO coupons(code, description, type, value, min_subtotal, max_discount, starts_at, ends_at,
                                    usage_limit, once_per_customer, active)
                VALUES (:code, :d, :t, :v, :min, :max, coalesce(:s, now()), :e, :lim, :once, :active)
                """).param("code", r.code().toUpperCase()).param("d", r.description()).param("t", r.type())
                .param("v", r.value()).param("min", r.minSubtotal() == null ? 0 : r.minSubtotal())
                .param("max", r.maxDiscount()).param("s", ts(r.startsAt())).param("e", ts(r.endsAt()))
                .param("lim", r.usageLimit()).param("once", r.oncePerCustomer() == null || r.oncePerCustomer())
                .param("active", r.active() == null || r.active()).update();
        audit.log("CREATE", "coupon", r.code().toUpperCase(), null);
    }

    public void updateCoupon(long id, CouponRequest r) {
        check(r);
        int n = jdbc.sql("""
                UPDATE coupons SET description = :d, type = :t, value = :v, min_subtotal = :min, max_discount = :max,
                       starts_at = coalesce(:s, starts_at), ends_at = :e, usage_limit = :lim,
                       once_per_customer = :once, active = :active
                WHERE id = :id
                """).param("d", r.description()).param("t", r.type()).param("v", r.value())
                .param("min", r.minSubtotal() == null ? 0 : r.minSubtotal()).param("max", r.maxDiscount())
                .param("s", ts(r.startsAt())).param("e", ts(r.endsAt())).param("lim", r.usageLimit())
                .param("once", r.oncePerCustomer() == null || r.oncePerCustomer())
                .param("active", r.active() == null || r.active()).param("id", id).update();
        if (n != 1) throw ApiException.notFound("Mã giảm giá " + id);
        audit.log("UPDATE", "coupon", id, null);
    }

    private static void check(CouponRequest r) {
        if ("PERCENT".equals(r.type()) && r.value() > 100) throw ApiException.badRequest("Phần trăm giảm tối đa 100");
        if (r.startsAt() != null && r.endsAt() != null && !r.endsAt().isAfter(r.startsAt())) {
            throw ApiException.badRequest("Thời gian kết thúc phải sau thời gian bắt đầu");
        }
    }

    // ---------- Flash sale ----------
    public record FlashItemRequest(@NotBlank String sku, @PositiveOrZero long salePrice, @Positive int quota) {}
    public record FlashSaleRequest(@NotBlank @Size(max = 120) String name, @NotNull Instant startsAt,
                                   @NotNull Instant endsAt, @NotEmpty List<@Valid FlashItemRequest> items) {}
    public record FlashSaleAdminView(long id, String name, Instant startsAt, Instant endsAt, boolean active,
                                     List<PromotionQueries.FlashItemView> items) {}

    @Transactional(readOnly = true)
    public List<FlashSaleAdminView> listFlashSales() {
        return jdbc.sql("SELECT id, name, starts_at, ends_at, active FROM flash_sales ORDER BY starts_at DESC LIMIT 50")
                .query((rs, i) -> new FlashSaleAdminView(rs.getLong(1), rs.getString(2), rs.getTimestamp(3).toInstant(),
                        rs.getTimestamp(4).toInstant(), rs.getBoolean(5), queries.items(rs.getLong(1)))).list();
    }

    public long createFlashSale(FlashSaleRequest r) {
        if (!r.endsAt().isAfter(r.startsAt())) throw ApiException.badRequest("Thời gian kết thúc phải sau thời gian bắt đầu");
        long id = jdbc.sql("INSERT INTO flash_sales(name, starts_at, ends_at) VALUES (:n, :s, :e) RETURNING id")
                .param("n", r.name()).param("s", ts(r.startsAt())).param("e", ts(r.endsAt())).query(Long.class).single();
        for (FlashItemRequest it : r.items()) {
            List<Long> price = jdbc.sql("SELECT price FROM product_variants WHERE sku = :s").param("s", it.sku().toUpperCase())
                    .query(Long.class).list();
            if (price.isEmpty()) throw ApiException.notFound("SKU " + it.sku());
            if (it.salePrice() >= price.getFirst()) throw ApiException.badRequest("Giá flash sale của " + it.sku() + " phải thấp hơn giá thường");
            jdbc.sql("""
                    INSERT INTO flash_sale_items(flash_sale_id, variant_id, sale_price, quota)
                    SELECT :f, id, :p, :q FROM product_variants WHERE sku = :s
                    """).param("f", id).param("p", it.salePrice()).param("q", it.quota()).param("s", it.sku().toUpperCase()).update();
        }
        audit.log("CREATE", "flash_sale", id, null);
        return id;
    }

    public void setFlashSaleActive(long id, boolean active) {
        if (jdbc.sql("UPDATE flash_sales SET active = :a WHERE id = :id").param("a", active).param("id", id).update() != 1) {
            throw ApiException.notFound("Flash sale " + id);
        }
        audit.log(active ? "ACTIVATE" : "DEACTIVATE", "flash_sale", id, null);
    }

    private static Timestamp ts(Instant i) { return i == null ? null : Timestamp.from(i); }
}
