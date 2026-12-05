package vn.shop.perfume.review;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.shop.perfume.shared.ApiException;
import vn.shop.perfume.shared.CurrentUser;
import vn.shop.perfume.shared.PageResponse;

/** Đánh giá chỉ dành cho khách đã nhận hàng (đơn DELIVERED) có sản phẩm đó. Mỗi khách 1 đánh giá / sản phẩm. */
@Service
public class ReviewService {
    private final JdbcClient jdbc;

    ReviewService(JdbcClient jdbc) { this.jdbc = jdbc; }

    public record ReviewRequest(@Min(1) @Max(5) int rating, @Size(max = 2000) String content) {}
    public record ReviewView(long id, String author, int rating, String content, String variantLabel, Instant createdAt) {}
    public record ReviewSummary(Double average, int count, Map<Integer, Integer> distribution) {}
    public record Eligibility(boolean canReview, String reason) {}

    @Transactional(readOnly = true)
    public PageResponse<ReviewView> list(String slug, Integer rating, int page, int size) {
        long pid = productId(slug);
        int sz = Math.clamp(size, 1, 50);
        String filter = rating == null ? "" : " AND r.rating = :rating ";
        var count = jdbc.sql("SELECT count(*) FROM reviews r WHERE r.product_id = :p AND r.approved" + filter).param("p", pid);
        if (rating != null) count = count.param("rating", rating);
        long total = count.query(Long.class).single();
        var q = jdbc.sql("""
                SELECT r.id, u.full_name, r.rating, r.content, r.variant_label, r.created_at
                FROM reviews r JOIN users u ON u.id = r.user_id
                WHERE r.product_id = :p AND r.approved""" + filter + " ORDER BY r.created_at DESC LIMIT :l OFFSET :o")
                .param("p", pid).param("l", sz).param("o", (long) Math.max(page, 0) * sz);
        if (rating != null) q = q.param("rating", rating);
        List<ReviewView> rows = q.query((rs, i) -> new ReviewView(rs.getLong(1), maskName(rs.getString(2)), rs.getInt(3),
                rs.getString(4), rs.getString(5), rs.getTimestamp(6).toInstant())).list();
        return PageResponse.of(rows, Math.max(page, 0), sz, total);
    }

    @Transactional(readOnly = true)
    public ReviewSummary summary(String slug) {
        long pid = productId(slug);
        Map<Integer, Integer> dist = new TreeMap<>(Comparator.reverseOrder());
        for (int i = 1; i <= 5; i++) dist.put(i, 0);
        jdbc.sql("SELECT rating, count(*) FROM reviews WHERE product_id = :p AND approved GROUP BY rating")
                .param("p", pid).query((rs, i) -> Map.entry(rs.getInt(1), rs.getInt(2))).list()
                .forEach(e -> dist.put(e.getKey(), e.getValue()));
        int count = dist.values().stream().mapToInt(Integer::intValue).sum();
        double sum = dist.entrySet().stream().mapToDouble(e -> e.getKey() * e.getValue()).sum();
        return new ReviewSummary(count == 0 ? null : Math.round(sum / count * 10) / 10.0, count, dist);
    }

    @Transactional(readOnly = true)
    public Eligibility eligibility(String slug) {
        Optional<Long> uid = CurrentUser.id();
        if (uid.isEmpty()) return new Eligibility(false, "Đăng nhập để đánh giá");
        long pid = productId(slug);
        if (alreadyReviewed(pid, uid.get())) return new Eligibility(false, "Bạn đã đánh giá sản phẩm này");
        if (deliveredOrder(pid, uid.get()).isEmpty()) return new Eligibility(false, "Chỉ khách đã nhận hàng mới được đánh giá");
        return new Eligibility(true, null);
    }

    @Transactional
    public ReviewView create(String slug, ReviewRequest r) {
        long uid = CurrentUser.id().orElseThrow(() -> ApiException.unauthorized("Cần đăng nhập"));
        long pid = productId(slug);
        if (alreadyReviewed(pid, uid)) throw ApiException.conflict("Bạn đã đánh giá sản phẩm này");
        Map<String, Object> order = deliveredOrder(pid, uid)
                .orElseThrow(() -> ApiException.unprocessable("Chỉ khách đã nhận hàng mới được đánh giá"));
        long id = jdbc.sql("""
                INSERT INTO reviews(product_id, user_id, order_id, rating, content, variant_label)
                VALUES (:p, :u, :o, :r, :c, :v) RETURNING id
                """).param("p", pid).param("u", uid).param("o", order.get("order_id")).param("r", r.rating())
                .param("c", r.content() == null ? null : r.content().trim()).param("v", order.get("label"))
                .query(Long.class).single();
        return jdbc.sql("""
                SELECT r.id, u.full_name, r.rating, r.content, r.variant_label, r.created_at
                FROM reviews r JOIN users u ON u.id = r.user_id WHERE r.id = :id
                """).param("id", id).query((rs, i) -> new ReviewView(rs.getLong(1), maskName(rs.getString(2)), rs.getInt(3),
                rs.getString(4), rs.getString(5), rs.getTimestamp(6).toInstant())).single();
    }

    /** Admin ẩn/hiện đánh giá vi phạm. */
    @Transactional
    public void setApproved(long id, boolean approved) {
        if (jdbc.sql("UPDATE reviews SET approved = :a WHERE id = :id").param("a", approved).param("id", id).update() != 1) {
            throw ApiException.notFound("Đánh giá " + id);
        }
    }

    public record AdminReviewView(long id, String productName, String author, int rating, String content,
                                  boolean approved, Instant createdAt) {}

    @Transactional(readOnly = true)
    public List<AdminReviewView> adminList() {
        return jdbc.sql("""
                SELECT r.id, p.name, u.full_name, r.rating, r.content, r.approved, r.created_at
                FROM reviews r JOIN products p ON p.id = r.product_id JOIN users u ON u.id = r.user_id
                ORDER BY r.created_at DESC LIMIT 200
                """).query((rs, i) -> new AdminReviewView(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getInt(4),
                rs.getString(5), rs.getBoolean(6), rs.getTimestamp(7).toInstant())).list();
    }

    private boolean alreadyReviewed(long pid, long uid) {
        return jdbc.sql("SELECT EXISTS(SELECT 1 FROM reviews WHERE product_id = :p AND user_id = :u)")
                .param("p", pid).param("u", uid).query(Boolean.class).single();
    }

    private Optional<Map<String, Object>> deliveredOrder(long pid, long uid) {
        return jdbc.sql("""
                SELECT o.id AS order_id,
                       CASE v.type WHEN 'DECANT' THEN 'Chiết ' WHEN 'TESTER' THEN 'Tester ' ELSE '' END || v.volume_ml || 'ml' AS label
                FROM orders o JOIN order_items oi ON oi.order_id = o.id JOIN product_variants v ON v.id = oi.variant_id
                WHERE o.user_id = :u AND o.status = 'DELIVERED' AND v.product_id = :p
                ORDER BY o.created_at DESC LIMIT 1
                """).param("u", uid).param("p", pid).query().listOfRows().stream().findFirst();
    }

    private long productId(String slug) {
        return jdbc.sql("SELECT id FROM products WHERE slug = :s").param("s", slug).query(Long.class).optional()
                .orElseThrow(() -> ApiException.notFound("Sản phẩm " + slug));
    }

    /** "Nguyễn Văn An" -> "Nguyễn V*** A**" : không lộ họ tên đầy đủ của khách. */
    static String maskName(String name) {
        if (name == null || name.isBlank()) return "Khách hàng";
        String[] parts = name.trim().split("\\s+");
        StringBuilder sb = new StringBuilder(parts[0]);
        for (int i = 1; i < parts.length; i++) sb.append(' ').append(parts[i].charAt(0)).append("***");
        return sb.toString();
    }
}
