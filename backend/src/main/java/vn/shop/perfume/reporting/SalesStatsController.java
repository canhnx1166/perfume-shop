package vn.shop.perfume.reporting;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Đọc thống kê do {@link SalesStatsConsumer} dựng từ Kafka. Chỉ có khi KAFKA_ENABLED=true. */
@RestController
@PreAuthorize("hasAnyRole('ADMIN','STAFF')")
@SecurityRequirement(name = "bearer")
@ConditionalOnProperty("app.kafka.enabled")
@Tag(name = "Dashboard (admin)")
class SalesStatsController {
    private final JdbcClient jdbc;

    SalesStatsController(JdbcClient jdbc) { this.jdbc = jdbc; }

    /** Mọi cột tính theo ngày ĐẶT đơn (giờ Việt Nam). paid không gồm COD: đơn COD không phát order.paid. */
    record Day(LocalDate day, long placed, long units, long placedAmount, long paid, long paidAmount,
               long cancelled, long cancelledAmount) {}

    @GetMapping("/api/v1/admin/reports/kafka-sales")
    @Operation(summary = "Thống kê theo ngày dựng từ sự kiện Kafka (đặt, thanh toán online, hủy)")
    List<Day> daily(@RequestParam(defaultValue = "7") int days) {
        return jdbc.sql("""
                SELECT (placed_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date AS day,
                       count(*) AS placed, coalesce(sum(units), 0) AS units, coalesce(sum(total), 0) AS placed_amount,
                       count(paid_at) AS paid, coalesce(sum(paid_amount), 0) AS paid_amount,
                       count(cancelled_at) AS cancelled,
                       coalesce(sum(total) FILTER (WHERE cancelled_at IS NOT NULL), 0) AS cancelled_amount
                FROM order_event_stats
                WHERE (placed_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date
                      > (now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date - :days
                GROUP BY 1 ORDER BY 1 DESC""")
                .param("days", Math.clamp(days, 1, 366)).query(Day.class).list();
    }
}
