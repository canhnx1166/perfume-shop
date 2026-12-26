package vn.shop.perfume.order;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Đơn hàng KHÔNG kèm thông tin cá nhân, dành cho trợ lý AI (module assistant).
 * Câu SQL chỉ chọn cột an toàn, nên tên, SĐT, email, địa chỉ, lời nhắn và lý do hủy không bao giờ rời khỏi DB.
 * Lời nhắn/lý do hủy bị loại thêm vì là chữ tự do người ngoài gõ: có thể chứa SĐT hoặc câu lệnh cài cho AI.
 */
@Service
@Transactional(readOnly = true, timeoutString = "${app.reports.query-timeout-seconds:15}")
public class OrderInsightService {
    private static final String COLUMNS = """
            SELECT o.code, o.status, o.payment_method, o.payment_status, o.total, o.created_at,
                   (SELECT coalesce(sum(i.qty), 0) FROM order_items i WHERE i.order_id = o.id)
              FROM orders o
            """;
    private static final RowMapper<OrderBrief> BRIEF = (rs, i) -> new OrderBrief(rs.getString(1), OrderStatus.valueOf(rs.getString(2)),
            PaymentMethod.valueOf(rs.getString(3)), PaymentStatus.valueOf(rs.getString(4)), rs.getLong(5),
            rs.getTimestamp(6).toInstant(), rs.getInt(7));

    private final JdbcClient jdbc;

    OrderInsightService(JdbcClient jdbc) { this.jdbc = jdbc; }

    public record OrderBrief(String code, OrderStatus status, PaymentMethod paymentMethod, PaymentStatus paymentStatus,
                             long total, Instant createdAt, int totalQty) {}
    public record Line(String sku, String productName, int qty, long unitPrice) {}
    public record Step(OrderStatus status, Instant at) {}
    public record OrderDetail(OrderBrief order, List<Line> items, List<Step> history) {}

    /** Đơn đang ở trạng thái này, cũ nhất trước (đơn chờ lâu nhất cần xử lý trước). */
    public List<OrderBrief> oldestFirst(OrderStatus status, int limit) {
        return jdbc.sql(COLUMNS + " WHERE o.status = :s ORDER BY o.created_at, o.id LIMIT :l")
                .param("s", status.name()).param("l", limit).query(BRIEF).list();
    }

    public Optional<OrderDetail> detail(String code) {
        return jdbc.sql(COLUMNS + " WHERE o.code = :c").param("c", code).query(BRIEF).optional()
                .map(o -> new OrderDetail(o,
                        jdbc.sql("""
                                SELECT i.sku_snapshot, i.product_name_snapshot, i.qty, i.unit_price
                                  FROM order_items i JOIN orders o ON o.id = i.order_id WHERE o.code = :c ORDER BY i.id""")
                                .param("c", code)
                                .query((rs, i) -> new Line(rs.getString(1), rs.getString(2), rs.getInt(3), rs.getLong(4))).list(),
                        jdbc.sql("""
                                SELECT h.to_status, h.created_at
                                  FROM order_status_history h JOIN orders o ON o.id = h.order_id WHERE o.code = :c ORDER BY h.id""")
                                .param("c", code)
                                .query((rs, i) -> new Step(OrderStatus.valueOf(rs.getString(1)), rs.getTimestamp(2).toInstant())).list()));
    }
}
