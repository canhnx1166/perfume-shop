package vn.shop.perfume.assistant;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.shop.perfume.order.OrderInsightService;
import vn.shop.perfume.order.OrderService;
import vn.shop.perfume.order.OrderStatus;
import vn.shop.perfume.reporting.DashboardService;
import vn.shop.perfume.shared.ApiException;

/**
 * Công cụ MCP cho trợ lý AI, CHỈ ĐỌC. Mọi truy vấn chạy trong transaction readOnly nên PostgreSQL từ chối lệnh ghi.
 * Kết quả được gửi tới nhà cung cấp AI: không thêm trường chứa thông tin khách (xem OrderInsightService).
 */
@Component
@ConditionalOnProperty(name = "spring.ai.mcp.server.enabled", havingValue = "true")
class ShopTools {
    private static final Logger log = LoggerFactory.getLogger(ShopTools.class);
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final int MAX_ROWS = 50;

    private final DashboardService dashboard;
    private final OrderService orders;
    private final OrderInsightService insight;
    private final TransactionTemplate readOnly;

    ShopTools(DashboardService dashboard, OrderService orders, OrderInsightService insight, PlatformTransactionManager txManager) {
        this.dashboard = dashboard; this.orders = orders; this.insight = insight;
        this.readOnly = new TransactionTemplate(txManager);
        readOnly.setReadOnly(true);
        readOnly.setTimeout(15);
    }

    record ShopSummary(LocalDate today, DashboardService.Summary summary, Map<OrderStatus, Long> ordersByStatus) {}
    record Revenue(LocalDate from, LocalDate to, long totalRevenue, long totalOrders, long totalGrossProfit,
                   List<DashboardService.DayPoint> days) {}
    record WaitingOrders(OrderStatus status, long totalWaiting, List<OrderInsightService.OrderBrief> oldestFirst) {}
    record LowStock(int totalVariants, List<DashboardService.LowStock> items) {}

    @McpTool(name = "shop_summary", title = "Tổng quan shop", annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false),
            description = "Tình hình shop lúc này: ngày hôm nay (giờ Việt Nam), doanh thu/số đơn/lãi gộp hôm nay, 30 ngày qua, "
                    + "số đơn theo từng trạng thái, số biến thể sắp hết hàng. Tiền tính bằng VND. "
                    + "Doanh thu gồm mọi đơn chưa hủy, kể cả đơn CHƯA thanh toán.")
    ShopSummary shopSummary() {
        return run("shop_summary", () -> new ShopSummary(LocalDate.now(VN), dashboard.refreshSummary(), orders.countByStatus(null)));
    }

    @McpTool(name = "revenue_by_day", title = "Doanh thu theo ngày", annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false),
            description = "Doanh thu, số đơn, lãi gộp từng ngày trong khoảng (tối đa 366 ngày, theo giờ Việt Nam) kèm tổng. VND. "
                    + "Gồm mọi đơn chưa hủy, kể cả chưa thanh toán. Số liệu có thể trễ tối đa 2 phút.")
    Revenue revenueByDay(@McpToolParam(description = "Ngày bắt đầu, dạng yyyy-MM-dd") String from,
                         @McpToolParam(description = "Ngày kết thúc (tính cả ngày này), dạng yyyy-MM-dd") String to) {
        return run("revenue_by_day", () -> {
            LocalDate f = date(from), t = date(to);
            var days = dashboard.revenue(f, t);
            return new Revenue(f, t, days.stream().mapToLong(DashboardService.DayPoint::revenue).sum(),
                    days.stream().mapToLong(DashboardService.DayPoint::orders).sum(),
                    days.stream().mapToLong(DashboardService.DayPoint::grossProfit).sum(), days);
        });
    }

    @McpTool(name = "top_products", title = "Sản phẩm bán chạy", annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false),
            description = "Sản phẩm bán chạy trong N ngày gần nhất (tính cả hôm nay): tên, SKU, số lượng, doanh thu VND. Có thể trễ tối đa 2 phút.")
    List<DashboardService.TopProduct> topProducts(
            @McpToolParam(description = "Số ngày, 1 đến 365. Mặc định 30", required = false) Integer days,
            @McpToolParam(description = "Số sản phẩm, 1 đến 50. Mặc định 10", required = false) Integer limit) {
        return run("top_products", () -> dashboard.topProducts(days == null ? 30 : days, limit == null ? 10 : limit));
    }

    @McpTool(name = "waiting_orders", title = "Đơn đang chờ", annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false),
            description = "Đơn đang ở một trạng thái, đơn cũ nhất trước, kèm tổng số. NEW = đơn COD chờ shop xác nhận; "
                    + "PENDING_PAYMENT = chờ khách thanh toán; CONFIRMED = chờ giao cho vận chuyển; SHIPPING = đang giao. "
                    + "Không có thông tin khách hàng; cần liên hệ khách thì mở đơn trong trang quản trị. createdAt là giờ UTC.")
    WaitingOrders waitingOrders(
            @McpToolParam(description = "NEW, PENDING_PAYMENT, CONFIRMED hoặc SHIPPING. Mặc định NEW", required = false) OrderStatus status,
            @McpToolParam(description = "Số đơn trả về, 1 đến 50. Mặc định 20", required = false) Integer limit) {
        return run("waiting_orders", () -> {
            OrderStatus s = status == null ? OrderStatus.NEW : status;
            return new WaitingOrders(s, orders.countByStatus(null).get(s), insight.oldestFirst(s, Math.clamp(limit == null ? 20 : limit, 1, MAX_ROWS)));
        });
    }

    @McpTool(name = "order_detail", title = "Chi tiết đơn", annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false),
            description = "Một đơn theo mã: trạng thái, thanh toán, các món, lịch sử trạng thái. Không có thông tin khách hàng. Giờ là UTC, tiền VND.")
    OrderInsightService.OrderDetail orderDetail(@McpToolParam(description = "Mã đơn") String code) {
        return run("order_detail", () -> insight.detail(code.strip().toUpperCase(Locale.ROOT))
                .orElseThrow(() -> ApiException.notFound("Không có đơn với mã này")));
    }

    @McpTool(name = "low_stock", title = "Hàng sắp hết", annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false, idempotentHint = true, openWorldHint = false),
            description = "Biến thể có tồn kho nhỏ hơn hoặc bằng ngưỡng, ít nhất trước. stockQty là tồn thực tế, reservedQty là phần đã giữ cho đơn; "
                    + "còn bán được = stockQty - reservedQty. Trả tối đa 50 dòng, totalVariants là tổng số.")
    LowStock lowStock(@McpToolParam(description = "Ngưỡng tồn kho. Bỏ trống = ngưỡng riêng của từng biến thể", required = false) Integer threshold) {
        return run("low_stock", () -> {
            var all = dashboard.lowStock(threshold);
            return new LowStock(all.size(), all.stream().limit(MAX_ROWS).toList());
        });
    }

    private static LocalDate date(String s) {
        try {
            return LocalDate.parse(s.strip());
        } catch (DateTimeParseException e) {
            throw ApiException.badRequest("Ngày phải có dạng yyyy-MM-dd");
        }
    }

    /** Spring AI gửi message của exception cho AI: lỗi nghiệp vụ thì được, lỗi khác (có thể chứa SQL) thì thay bằng câu chung. */
    <T> T run(String tool, Supplier<T> body) {
        try {
            T result = readOnly.execute(tx -> body.get());
            log.info("MCP {} ok", tool);
            return result;
        } catch (ApiException e) {
            log.info("MCP {} từ chối: {}", tool, e.getMessage());
            throw e;
        } catch (RuntimeException e) {
            log.error("MCP {} lỗi", tool, e);
            throw new IllegalStateException("Không đọc được số liệu, xem log của backend");
        }
    }
}
