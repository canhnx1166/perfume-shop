package vn.shop.perfume.reporting;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.shop.perfume.shared.ApiException;

/**
 * Số liệu cho trang Tổng quan kiểu "dashboard": KPI so với kỳ trước, mục tiêu tháng, doanh thu theo danh mục,
 * khách theo tỉnh/thành, phễu chuyển đổi, nguồn truy cập. Kỳ = N ngày gần nhất tính cả hôm nay (giờ VN),
 * kỳ trước = N ngày liền trước. Đơn đã hủy không tính.
 *
 * Nguồn số liệu: doanh thu/đơn/khách/danh mục/tỉnh/giỏ bỏ dở lấy từ bảng thật (orders, order_items, carts).
 * Khách truy cập, xem sản phẩm, thêm giỏ, vào thanh toán, nguồn truy cập lấy từ site_events (bắt đầu ghi từ V9),
 * nên trước ngày trackingSince các số này bằng 0.
 */
@Service
@Transactional(readOnly = true, timeoutString = "${app.reports.query-timeout-seconds:15}")
public class OverviewService {
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private final JdbcClient jdbc;

    OverviewService(JdbcClient jdbc) { this.jdbc = jdbc; }

    public record Compare(long current, long previous) {}
    public record Monthly(String month, Long target, long revenue, long lastMonthSamePeriod, long lastMonthTotal) {}
    public record NamedValue(String name, long value) {}
    public record Funnel(long productViews, long addToCart, long checkout, long purchases, long abandonedCarts) {}
    public record Overview(LocalDate from, LocalDate to, int days,
                           Compare sales, Compare orders, Compare visitors, Instant trackingSince,
                           Monthly monthly, List<NamedValue> categories,
                           Compare activeCustomers, List<NamedValue> provinces,
                           Funnel funnel, Funnel previousFunnel, List<NamedValue> sources) {}

    private static OffsetDateTime start(LocalDate d) { return d.atStartOfDay(VN).toOffsetDateTime(); }

    public Overview overview(int days) {
        int n = Math.clamp(days, 1, 366);
        LocalDate to = DashboardService.today();
        LocalDate from = to.minusDays(n - 1L);
        LocalDate pTo = from.minusDays(1), pFrom = pTo.minusDays(n - 1L);

        long[] cur = salesOrders(from, to), prev = salesOrders(pFrom, pTo);
        Instant since = jdbc.sql("SELECT min(created_at) FROM site_events").query(Instant.class).optional().orElse(null);
        return new Overview(from, to, n,
                new Compare(cur[0], prev[0]), new Compare(cur[1], prev[1]),
                new Compare(visitors(from, to), visitors(pFrom, pTo)), since,
                monthly(to), categories(from, to),
                new Compare(activeCustomers(from, to), activeCustomers(pFrom, pTo)), provinces(from, to),
                funnel(from, to, cur[1]), funnel(pFrom, pTo, prev[1]), sources(from, to));
    }

    private long[] salesOrders(LocalDate f, LocalDate t) {
        return jdbc.sql("SELECT coalesce(sum(revenue),0), coalesce(sum(orders),0) FROM fn_revenue_by_day(:f, :t)")
                .param("f", f).param("t", t)
                .query((rs, i) -> new long[]{rs.getLong(1), rs.getLong(2)}).single();
    }

    private long visitors(LocalDate f, LocalDate t) {
        return jdbc.sql("SELECT count(DISTINCT visitor_id) FROM site_events WHERE created_at >= :a AND created_at < :b")
                .param("a", start(f)).param("b", start(t.plusDays(1))).query(Long.class).single();
    }

    private Monthly monthly(LocalDate today) {
        YearMonth ym = YearMonth.from(today);
        LocalDate first = ym.atDay(1);
        YearMonth last = ym.minusMonths(1);
        LocalDate lastSameDay = last.atDay(Math.min(today.getDayOfMonth(), last.lengthOfMonth()));
        Long target = jdbc.sql("SELECT amount FROM sales_targets WHERE month = :m").param("m", first).query(Long.class).optional().orElse(null);
        return new Monthly(ym.toString(), target, salesOrders(first, today)[0],
                salesOrders(last.atDay(1), lastSameDay)[0], salesOrders(last.atDay(1), last.atEndOfMonth())[0]);
    }

    /** Doanh thu theo danh mục (giá bán × SL, trước mã giảm giá đơn hàng); top 4 + "Khác". */
    private List<NamedValue> categories(LocalDate f, LocalDate t) {
        List<NamedValue> all = jdbc.sql("""
                SELECT coalesce(c.name, 'Chưa phân loại'), sum(oi.unit_price * oi.qty)::bigint
                  FROM order_items oi
                  JOIN orders o ON o.id = oi.order_id
                  JOIN product_variants v ON v.id = oi.variant_id
                  JOIN products p ON p.id = v.product_id
                  LEFT JOIN categories c ON c.id = p.category_id
                 WHERE o.status <> 'CANCELLED' AND o.created_at >= :a AND o.created_at < :b
                 GROUP BY 1 ORDER BY 2 DESC""")
                .param("a", start(f)).param("b", start(t.plusDays(1)))
                .query((rs, i) -> new NamedValue(rs.getString(1), rs.getLong(2))).list();
        if (all.size() <= 5) return all;
        List<NamedValue> out = new ArrayList<>(all.subList(0, 4));
        out.add(new NamedValue("Khác", all.subList(4, all.size()).stream().mapToLong(NamedValue::value).sum()));
        return out;
    }

    /** Khách có đơn trong kỳ, nhận diện theo SĐT (gồm cả khách không đăng ký tài khoản). */
    private long activeCustomers(LocalDate f, LocalDate t) {
        return jdbc.sql("SELECT count(DISTINCT customer_phone) FROM orders WHERE status <> 'CANCELLED' AND created_at >= :a AND created_at < :b")
                .param("a", start(f)).param("b", start(t.plusDays(1))).query(Long.class).single();
    }

    private List<NamedValue> provinces(LocalDate f, LocalDate t) {
        return jdbc.sql("""
                SELECT coalesce(nullif(trim(shipping_address->>'province'), ''), 'Không rõ'), count(DISTINCT customer_phone)
                  FROM orders WHERE status <> 'CANCELLED' AND created_at >= :a AND created_at < :b
                 GROUP BY 1 ORDER BY 2 DESC, 1 LIMIT 5""")
                .param("a", start(f)).param("b", start(t.plusDays(1)))
                .query((rs, i) -> new NamedValue(rs.getString(1), rs.getLong(2))).list();
    }

    /**
     * Bước 1–3: số khách (visitor) khác nhau có sự kiện tương ứng. Bước 4: số đơn thật.
     * Giỏ bỏ dở: giỏ còn hàng, cập nhật lần cuối trong kỳ và đã hơn 1 giờ không động tới (giỏ được xóa sạch khi đặt đơn).
     */
    private Funnel funnel(LocalDate f, LocalDate t, long orders) {
        var a = start(f); var b = start(t.plusDays(1));
        long[] steps = jdbc.sql("""
                SELECT count(DISTINCT visitor_id) FILTER (WHERE type = 'PRODUCT_VIEW'),
                       count(DISTINCT visitor_id) FILTER (WHERE type = 'ADD_TO_CART'),
                       count(DISTINCT visitor_id) FILTER (WHERE type = 'BEGIN_CHECKOUT')
                  FROM site_events WHERE created_at >= :a AND created_at < :b""")
                .param("a", a).param("b", b)
                .query((rs, i) -> new long[]{rs.getLong(1), rs.getLong(2), rs.getLong(3)}).single();
        long abandoned = jdbc.sql("""
                SELECT count(*) FROM carts c
                 WHERE c.updated_at >= :a AND c.updated_at < :b AND c.updated_at < now() - interval '1 hour'
                   AND EXISTS (SELECT 1 FROM cart_items ci WHERE ci.cart_id = c.id)""")
                .param("a", a).param("b", b).query(Long.class).single();
        return new Funnel(steps[0], steps[1], steps[2], orders, abandoned);
    }

    private List<NamedValue> sources(LocalDate f, LocalDate t) {
        return jdbc.sql("""
                SELECT coalesce(source, 'DIRECT'), count(*) FROM site_events
                 WHERE type = 'SESSION_START' AND created_at >= :a AND created_at < :b
                 GROUP BY 1 ORDER BY 2 DESC""")
                .param("a", start(f)).param("b", start(t.plusDays(1)))
                .query((rs, i) -> new NamedValue(rs.getString(1), rs.getLong(2))).list();
    }

    @Transactional
    public Monthly setTarget(String month, long amount, String by) {
        YearMonth ym;
        try { ym = YearMonth.parse(month); } catch (RuntimeException e) { throw ApiException.badRequest("Tháng phải có dạng yyyy-MM"); }
        if (amount <= 0) throw ApiException.badRequest("Mục tiêu phải lớn hơn 0");
        jdbc.sql("""
                INSERT INTO sales_targets(month, amount, updated_by) VALUES (:m, :a, :u)
                ON CONFLICT (month) DO UPDATE SET amount = EXCLUDED.amount, updated_by = EXCLUDED.updated_by, updated_at = now()""")
                .param("m", ym.atDay(1)).param("a", amount).param("u", by).update();
        return monthly(DashboardService.today());
    }
}
