package vn.shop.perfume.reporting;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import vn.shop.perfume.order.OrderEvents;

/**
 * Module reporting nghe sự kiện đơn hàng (outbox qua event_publication) để ghi nhận hoạt động.
 * Cache dashboard được xóa ở đây khi có đơn mới / hủy (xem DashboardCache).
 */
@Component
class OrderActivityListener {
    private static final Logger log = LoggerFactory.getLogger(OrderActivityListener.class);

    @ApplicationModuleListener
    void on(OrderEvents.OrderPlaced e) {
        log.info("Đơn mới {} - {} sản phẩm - {}đ", e.code(), e.items().size(), e.total());
    }

    @ApplicationModuleListener
    void on(OrderEvents.OrderCancelled e) {
        log.info("Đơn {} đã hủy ({})", e.code(), e.reason());
    }
}
