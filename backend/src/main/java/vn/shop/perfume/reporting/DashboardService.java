package vn.shop.perfume.reporting;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import vn.shop.perfume.shared.CacheNames;
import org.springframework.transaction.annotation.Transactional;
import vn.shop.perfume.shared.ApiException;

/**
 * Số liệu tổng quan cho trang admin. Ngày tính theo giờ Việt Nam.
 * Báo cáo theo ngày / top sản phẩm / sắp hết hàng dùng function fn_revenue_by_day, fn_top_products,
 * fn_low_stock trong PostgreSQL (V3__db_functions.sql); các function bỏ qua đơn đã hủy.
 */
@Service
// Timeout truy vấn báo cáo (giây): Spring đặt Statement.setQueryTimeout cho mọi câu SQL trong transaction, truy vấn
// chậm bất thường bị hủy thay vì giữ kết nối pool mãi.
@Transactional(readOnly = true, timeoutString = "${app.reports.query-timeout-seconds:15}")
public class DashboardService {
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private final JdbcClient jdbc;

    DashboardService(JdbcClient jdbc) { this.jdbc = jdbc; }

    public record Summary(long revenueToday, long ordersToday, long grossProfitToday, long pendingOrders,
                          long lowStockVariants, long revenue30d, long orders30d, long customers) implements Serializable {}
    public record DayPoint(LocalDate day, long revenue, long orders, long grossProfit) implements Serializable {}
    public record TopProduct(String name, String sku, long qty, long revenue) implements Serializable {}
    public record LowStock(String sku, String productName, int volumeMl, int stockQty, int reservedQty, int threshold) {}

    static LocalDate today() { return LocalDate.now(VN); }

    /** Cache 2 phút; ReportCacheRefresher làm mới định kỳ nên trang Tổng quan luôn mở nhanh. */
    @Cacheable(cacheNames = CacheNames.DASHBOARD, key = "'summary'")
    public Summary summary() { return computeSummary(); }

    @CachePut(cacheNames = CacheNames.DASHBOARD, key = "'summary'")
    public Summary refreshSummary() { return computeSummary(); }

    private Summary computeSummary() {
        LocalDate today = today();
        DayPoint t = revenue(today, today).getFirst();
        var last30 = revenue(today.minusDays(29), today);
        long pending = jdbc.sql("SELECT count(*) FROM orders WHERE status IN ('NEW','CONFIRMED')").query(Long.class).single();
        long low = jdbc.sql("SELECT count(*) FROM fn_low_stock(NULL)").query(Long.class).single();
        long customers = jdbc.sql("SELECT count(*) FROM users WHERE role = 'CUSTOMER'").query(Long.class).single();
        return new Summary(t.revenue(), t.orders(), t.grossProfit(), pending, low,
                last30.stream().mapToLong(DayPoint::revenue).sum(), last30.stream().mapToLong(DayPoint::orders).sum(), customers);
    }

    /** Doanh thu từng ngày trong [from, to] (gồm cả ngày không có đơn). */
    @Cacheable(cacheNames = CacheNames.REPORTS, key = "'rev:' + #from + ':' + #to")
    public List<DayPoint> revenue(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) throw ApiException.badRequest("Ngày bắt đầu phải trước ngày kết thúc");
        if (from.plusDays(366).isBefore(to)) throw ApiException.badRequest("Tối đa 366 ngày");
        return jdbc.sql("SELECT day, revenue, orders, gross_profit FROM fn_revenue_by_day(:f, :t)")
                .param("f", from).param("t", to)
                .query((rs, i) -> new DayPoint(rs.getDate(1).toLocalDate(), rs.getLong(2), rs.getLong(3), rs.getLong(4))).list();
    }

    public List<DayPoint> daily(int days) {
        int d = Math.clamp(days, 1, 90);
        LocalDate today = today();
        return revenue(today.minusDays(d - 1L), today);
    }

    public List<TopProduct> topProducts(int days, int limit) {
        LocalDate today = today();
        return topProducts(today.minusDays(Math.clamp(days, 1, 365) - 1L), today, limit);
    }

    @Cacheable(cacheNames = CacheNames.REPORTS, key = "'top:' + #from + ':' + #to + ':' + #limit")
    public List<TopProduct> topProducts(LocalDate from, LocalDate to, int limit) {
        return jdbc.sql("SELECT product_name, sku, qty, revenue FROM fn_top_products(:f, :t, :l)")
                .param("f", from).param("t", to).param("l", Math.clamp(limit, 1, 50))
                .query((rs, i) -> new TopProduct(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getLong(4))).list();
    }

    /** threshold null = ngưỡng riêng của từng biến thể. */
    public List<LowStock> lowStock(Integer threshold) {
        return jdbc.sql("SELECT sku, product_name, volume_ml, stock_qty, reserved_qty, threshold FROM fn_low_stock(CAST(:th AS int))")
                .param("th", threshold)
                .query((rs, i) -> new LowStock(rs.getString(1), rs.getString(2), rs.getInt(3), rs.getInt(4), rs.getInt(5), rs.getInt(6))).list();
    }
}
