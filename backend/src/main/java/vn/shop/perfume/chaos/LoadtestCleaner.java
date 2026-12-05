package vn.shop.perfume.chaos;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import vn.shop.perfume.order.OrderService;
import vn.shop.perfume.order.OrderStatus;

/**
 * Dọn đơn do k6 đặt thử. Đơn LOADTEST nhận diện bằng CẢ HAI dấu: tên khách bắt đầu "LOADTEST" và ghi chú đúng
 * "LOADTEST" — đơn thật không bao giờ bị chạm. Hủy qua OrderService (trả kho đã giữ, ghi lịch sử) rồi xóa hẳn.
 */
@Component
@Profile("chaos")
class LoadtestCleaner {
    private static final Logger log = LoggerFactory.getLogger(LoadtestCleaner.class);
    static final String MARK = "LOADTEST";
    private static final String WHERE = "customer_name LIKE 'LOADTEST%' AND note = 'LOADTEST'";

    record Result(int cancelled, int deleted) {}

    private final JdbcClient jdbc;
    private final OrderService orders;

    LoadtestCleaner(JdbcClient jdbc, OrderService orders) { this.jdbc = jdbc; this.orders = orders; }

    Result cleanup() {
        List<String> open = jdbc.sql("SELECT code FROM orders WHERE " + WHERE + " AND status IN ('NEW','PENDING_PAYMENT','CONFIRMED')")
                .query(String.class).list();
        int cancelled = 0;
        for (String code : open) {
            try {
                orders.changeStatus(code, OrderStatus.CANCELLED, "Dọn dữ liệu LOADTEST", "chaos");
                cancelled++;
            } catch (RuntimeException e) {
                log.warn("Không hủy được đơn LOADTEST {}: {}", code, e.getMessage());
            }
        }
        // chỉ xóa đơn đã hủy (kho đã trả); bảng con xóa theo ON DELETE CASCADE
        int deleted = jdbc.sql("DELETE FROM orders WHERE " + WHERE + " AND status = 'CANCELLED'").update();
        log.warn("CHAOS: đã hủy {} và xóa {} đơn LOADTEST", cancelled, deleted);
        return new Result(cancelled, deleted);
    }
}
