package vn.shop.perfume.risk;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Cảnh báo của các đơn chưa giao: đơn được giao đi hoặc hủy thì cảnh báo tự biến mất khỏi danh sách. */
@RestController
@PreAuthorize("hasAnyRole('ADMIN','STAFF')")
@SecurityRequirement(name = "bearer")
@Tag(name = "Orders (admin)")
class OrderAlerts {
    private final JdbcClient jdbc;

    OrderAlerts(JdbcClient jdbc) { this.jdbc = jdbc; }

    record Alert(String orderCode, String rule, int orderCount, int windowMinutes, Instant createdAt) {}

    @GetMapping("/api/v1/admin/order-alerts")
    @Operation(summary = "Đơn có dấu hiệu bất thường đang chờ xử lý (risk-service gửi qua Kafka)")
    List<Alert> open() {
        return jdbc.sql("""
                SELECT a.order_code, a.rule, a.order_count, a.window_minutes, a.created_at
                FROM order_alerts a JOIN orders o ON o.code = a.order_code
                WHERE o.status IN ('NEW', 'PENDING_PAYMENT', 'CONFIRMED') ORDER BY a.created_at DESC, a.order_code LIMIT 50""")
                .query((rs, n) -> new Alert(rs.getString(1), rs.getString(2), rs.getInt(3), rs.getInt(4), rs.getTimestamp(5).toInstant()))
                .list();
    }
}
