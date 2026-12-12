package vn.shop.perfume.review;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.*;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.shop.perfume.shared.ApiException;
import vn.shop.perfume.shared.CacheNames;
import vn.shop.perfume.shared.CurrentUser;
import vn.shop.perfume.shared.PageResponse;

/**
 * Đánh giá chỉ dành cho khách đã nhận hàng (đơn DELIVERED) có sản phẩm đó.
 * Khách có tài khoản: 1 đánh giá / sản phẩm. Khách vãng lai: đánh giá từ trang tra cứu đơn (mã đơn + SĐT),
 * 1 đánh giá / sản phẩm / đơn. Đánh giá hiện ngay; admin ẩn đánh giá vi phạm ở /admin/danh-gia.
 */
@Service
public class ReviewService {
    private static final String LABEL =
            "CASE v.type WHEN 'DECANT' THEN 'Chiết ' WHEN 'TESTER' THEN 'Tester ' ELSE '' END || v.volume_ml || 'ml'";
    private final JdbcClient jdbc;
    private final CacheManager caches;

    ReviewService(JdbcClient jdbc, CacheManager caches) { this.jdbc = jdbc; this.caches = caches; }

    public record ReviewRequest(@Min(1) @Max(5) int rating, @Size(max = 2000) String content) {}
    public record ReviewView(long id, String author, int rating, String content, String variantLabel, Instant createdAt,
                             List<CommentView> comments) {}
    /** Bình luận dưới đánh giá; fromShop = shop phản hồi; mine = của người đang xem (được xóa). */
    public record CommentView(long id, String author, boolean fromShop, String content, Instant createdAt, boolean mine) {}
    public record CommentRequest(@NotBlank @Size(max = 1000) String content) {}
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
                SELECT r.id, COALESCE(u.full_name, r.author_name), r.rating, r.content, r.variant_label, r.created_at
                FROM reviews r LEFT JOIN users u ON u.id = r.user_id
                WHERE r.product_id = :p AND r.approved""" + filter + " ORDER BY r.created_at DESC LIMIT :l OFFSET :o")
                .param("p", pid).param("l", sz).param("o", (long) Math.max(page, 0) * sz);
        if (rating != null) q = q.param("rating", rating);
        List<ReviewView> rows = q.query((rs, i) -> new ReviewView(rs.getLong(1), maskName(rs.getString(2)), rs.getInt(3),
                rs.getString(4), rs.getString(5), rs.getTimestamp(6).toInstant(), List.of())).list();
        Map<Long, List<CommentView>> comments = comments(rows.stream().map(ReviewView::id).toList());
        rows = rows.stream().map(r -> new ReviewView(r.id(), r.author(), r.rating(), r.content(), r.variantLabel(), r.createdAt(),
                comments.getOrDefault(r.id(), List.of()))).toList();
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
        evictProduct(slug);
        return view(id);
    }

    private ReviewView view(long id) {
        return jdbc.sql("""
                SELECT r.id, COALESCE(u.full_name, r.author_name), r.rating, r.content, r.variant_label, r.created_at
                FROM reviews r LEFT JOIN users u ON u.id = r.user_id WHERE r.id = :id
                """).param("id", id).query((rs, i) -> new ReviewView(rs.getLong(1), maskName(rs.getString(2)), rs.getInt(3),
                rs.getString(4), rs.getString(5), rs.getTimestamp(6).toInstant(), List.of())).single();
    }

    // ======================= Bình luận dưới đánh giá =======================

    /** Bình luận đang hiện của các đánh giá, cũ trước mới sau. */
    private Map<Long, List<CommentView>> comments(List<Long> reviewIds) {
        if (reviewIds.isEmpty()) return Map.of();
        long me = CurrentUser.id().orElse(-1L);
        Map<Long, List<CommentView>> out = new HashMap<>();
        jdbc.sql("""
                SELECT c.review_id, c.id, u.full_name, c.from_shop, c.content, c.created_at, c.user_id
                FROM review_comments c JOIN users u ON u.id = c.user_id
                WHERE c.review_id IN (:ids) AND c.approved ORDER BY c.created_at, c.id
                """).param("ids", reviewIds).query((rs, i) -> {
                    boolean shop = rs.getBoolean(4);
                    out.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(new CommentView(rs.getLong(2),
                            shop ? "Shop phản hồi" : maskName(rs.getString(3)), shop, rs.getString(5),
                            rs.getTimestamp(6).toInstant(), rs.getLong(7) == me));
                    return 0;
                }).list();
        return out;
    }

    /**
     * Khách có tài khoản bình luận / hỏi thêm dưới đánh giá; ADMIN/STAFF bình luận thì hiện là "Shop phản hồi".
     * Chỉ bình luận được dưới đánh giá đang hiện.
     */
    @Transactional
    public CommentView comment(long reviewId, CommentRequest r) {
        long uid = CurrentUser.id().orElseThrow(() -> ApiException.unauthorized("Cần đăng nhập"));
        boolean visible = jdbc.sql("SELECT approved FROM reviews WHERE id = :id").param("id", reviewId).query(Boolean.class)
                .optional().orElse(false);
        if (!visible) throw ApiException.notFound("Đánh giá " + reviewId);
        long id = jdbc.sql("""
                INSERT INTO review_comments(review_id, user_id, from_shop, content) VALUES (:r, :u, :s, :c) RETURNING id
                """).param("r", reviewId).param("u", uid).param("s", isStaff()).param("c", r.content().trim())
                .query(Long.class).single();
        return comments(List.of(reviewId)).get(reviewId).stream().filter(c -> c.id() == id).findFirst().orElseThrow();
    }

    /** Người viết xóa bình luận của mình; ADMIN/STAFF xóa được mọi bình luận. */
    @Transactional
    public void deleteComment(long commentId) {
        long uid = CurrentUser.id().orElseThrow(() -> ApiException.unauthorized("Cần đăng nhập"));
        int n = isStaff()
                ? jdbc.sql("DELETE FROM review_comments WHERE id = :id").param("id", commentId).update()
                : jdbc.sql("DELETE FROM review_comments WHERE id = :id AND user_id = :u").param("id", commentId).param("u", uid).update();
        if (n == 0) throw ApiException.notFound("Bình luận " + commentId);
    }

    /** Admin ẩn/hiện bình luận vi phạm. */
    @Transactional
    public void setCommentApproved(long commentId, boolean approved) {
        if (jdbc.sql("UPDATE review_comments SET approved = :a WHERE id = :id").param("a", approved).param("id", commentId).update() == 0)
            throw ApiException.notFound("Bình luận " + commentId);
    }

    private static boolean isStaff() {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()) || "ROLE_STAFF".equals(a.getAuthority()));
    }

    // ======================= Sản phẩm chờ đánh giá =======================

    /** Sản phẩm trong đơn đã giao, kèm cờ đã đánh giá chưa (trang "Đơn mua" / tra cứu đơn hiện nút Đánh giá). */
    public record Reviewable(String orderCode, String productSlug, String brandSlug, String productName, String variantLabel,
                             boolean reviewed) {}

    /** Khách có tài khoản: mọi sản phẩm đã nhận (mỗi sản phẩm 1 dòng, theo đơn gần nhất). */
    @Transactional(readOnly = true)
    public List<Reviewable> myReviewables() {
        long uid = CurrentUser.id().orElseThrow(() -> ApiException.unauthorized("Cần đăng nhập"));
        return jdbc.sql("""
                SELECT DISTINCT ON (p.id) o.code, p.slug, b.slug, p.name, %s,
                       EXISTS(SELECT 1 FROM reviews r WHERE r.product_id = p.id AND r.user_id = :u)
                FROM orders o JOIN order_items oi ON oi.order_id = o.id JOIN product_variants v ON v.id = oi.variant_id
                JOIN products p ON p.id = v.product_id JOIN brands b ON b.id = p.brand_id
                WHERE o.user_id = :u AND o.status = 'DELIVERED'
                ORDER BY p.id, o.created_at DESC
                """.formatted(LABEL)).param("u", uid).query(ReviewService::reviewable).list();
    }

    // ======================= Khách vãng lai: đánh giá qua mã đơn + SĐT =======================

    public record GuestReviewRequest(@NotBlank String phone, @NotBlank String productSlug,
                                     @Min(1) @Max(5) int rating, @Size(max = 2000) String content) {}

    /** Sản phẩm của đơn đã giao (khớp SĐT đặt hàng), kèm cờ đã đánh giá chưa. */
    @Transactional(readOnly = true)
    public List<Reviewable> orderReviewables(String code, String phone) {
        long orderId = deliveredOrderOf(code, phone);
        return jdbc.sql("""
                SELECT DISTINCT ON (p.id) o.code, p.slug, b.slug, p.name, %s,
                       EXISTS(SELECT 1 FROM reviews r WHERE r.product_id = p.id
                              AND (r.order_id = o.id OR (o.user_id IS NOT NULL AND r.user_id = o.user_id)))
                FROM orders o JOIN order_items oi ON oi.order_id = o.id JOIN product_variants v ON v.id = oi.variant_id
                JOIN products p ON p.id = v.product_id JOIN brands b ON b.id = p.brand_id
                WHERE o.id = :o ORDER BY p.id
                """.formatted(LABEL)).param("o", orderId).query(ReviewService::reviewable).list();
    }

    @Transactional
    public ReviewView createForOrder(String code, GuestReviewRequest r) {
        long orderId = deliveredOrderOf(code, r.phone());
        long pid = productId(r.productSlug());
        Map<String, Object> row = jdbc.sql("""
                SELECT o.user_id, o.customer_name, %s AS label
                FROM orders o JOIN order_items oi ON oi.order_id = o.id JOIN product_variants v ON v.id = oi.variant_id
                WHERE o.id = :o AND v.product_id = :p LIMIT 1
                """.formatted(LABEL)).param("o", orderId).param("p", pid).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> ApiException.unprocessable("Đơn " + code + " không có sản phẩm này"));
        Long userId = row.get("user_id") == null ? null : ((Number) row.get("user_id")).longValue();
        boolean dup = userId != null ? alreadyReviewed(pid, userId)
                : jdbc.sql("SELECT EXISTS(SELECT 1 FROM reviews WHERE product_id = :p AND order_id = :o)")
                        .param("p", pid).param("o", orderId).query(Boolean.class).single();
        if (dup) throw ApiException.conflict("Sản phẩm này đã được đánh giá");
        // Đơn của khách có tài khoản: gắn vào tài khoản (giữ quy tắc 1 đánh giá / sản phẩm / tài khoản)
        long id = jdbc.sql("""
                INSERT INTO reviews(product_id, user_id, order_id, rating, content, variant_label, author_name)
                VALUES (:p, :u, :o, :r, :c, :v, :a) RETURNING id
                """).param("p", pid).param("u", userId).param("o", orderId).param("r", r.rating())
                .param("c", r.content() == null || r.content().isBlank() ? null : r.content().trim())
                .param("v", row.get("label")).param("a", row.get("customer_name"))
                .query(Long.class).single();
        evictProduct(r.productSlug());
        return view(id);
    }

    /** Đơn đã giao khớp mã + SĐT; sai thì 404 (không lộ đơn tồn tại). */
    private long deliveredOrderOf(String code, String phone) {
        Map<String, Object> o = jdbc.sql("""
                SELECT id, status FROM orders
                WHERE code = upper(:c) AND normalize_phone(customer_phone) = normalize_phone(:ph)
                """).param("c", code).param("ph", phone == null ? "" : phone).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("Đơn " + code));
        if (!"DELIVERED".equals(o.get("status"))) throw ApiException.unprocessable("Chỉ đánh giá được khi đơn đã giao");
        return ((Number) o.get("id")).longValue();
    }

    private static Reviewable reviewable(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Reviewable(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getBoolean(6));
    }

    /** Số sao / số đánh giá ở đầu trang sản phẩm nằm trong cache chi tiết sản phẩm: xóa để hiện ngay. */
    private void evictProduct(String slug) {
        Cache c = caches.getCache(CacheNames.PRODUCT_DETAIL);
        if (c != null) c.evict(slug);
    }

    /** Admin ẩn/hiện đánh giá vi phạm. */
    @Transactional
    public void setApproved(long id, boolean approved) {
        String slug = jdbc.sql("UPDATE reviews r SET approved = :a FROM products p WHERE p.id = r.product_id AND r.id = :id RETURNING p.slug")
                .param("a", approved).param("id", id).query(String.class).optional()
                .orElseThrow(() -> ApiException.notFound("Đánh giá " + id));
        evictProduct(slug);
    }

    public record AdminReviewView(long id, String productName, String productPath, String author, int rating, String content,
                                  boolean approved, Instant createdAt, List<AdminCommentView> comments) {}
    public record AdminCommentView(long id, String author, boolean fromShop, String content, boolean approved, Instant createdAt) {}

    @Transactional(readOnly = true)
    public List<AdminReviewView> adminList() {
        List<AdminReviewView> rows = jdbc.sql("""
                SELECT r.id, p.name, '/nuoc-hoa/' || b.slug || '/' || p.slug, COALESCE(u.full_name, r.author_name), r.rating, r.content, r.approved, r.created_at
                FROM reviews r JOIN products p ON p.id = r.product_id JOIN brands b ON b.id = p.brand_id LEFT JOIN users u ON u.id = r.user_id
                ORDER BY r.created_at DESC LIMIT 200
                """).query((rs, i) -> new AdminReviewView(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                rs.getInt(5), rs.getString(6), rs.getBoolean(7), rs.getTimestamp(8).toInstant(), new ArrayList<>())).list();
        if (rows.isEmpty()) return rows;
        Map<Long, AdminReviewView> byId = new HashMap<>();
        rows.forEach(r -> byId.put(r.id(), r));
        jdbc.sql("""
                SELECT c.review_id, c.id, u.full_name, c.from_shop, c.content, c.approved, c.created_at
                FROM review_comments c JOIN users u ON u.id = c.user_id WHERE c.review_id IN (:ids) ORDER BY c.created_at, c.id
                """).param("ids", byId.keySet()).query((rs, i) -> {
                    byId.get(rs.getLong(1)).comments().add(new AdminCommentView(rs.getLong(2),
                            rs.getBoolean(4) ? "Shop · " + rs.getString(3) : rs.getString(3), rs.getBoolean(4), rs.getString(5),
                            rs.getBoolean(6), rs.getTimestamp(7).toInstant()));
                    return 0;
                }).list();
        return rows;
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
