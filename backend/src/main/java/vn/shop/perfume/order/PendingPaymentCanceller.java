package vn.shop.perfume.order;

import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Mỗi 5 phút hủy đơn PENDING_PAYMENT quá hạn và trả kho. Chỉ có tác dụng khi bật thanh toán online (Sprint 3).
 * Chạy nhiều instance an toàn vì changeStatus khóa dòng + kiểm tra trạng thái; thêm ShedLock khi scale ngang.
 */
@Component
class PendingPaymentCanceller {
    private static final Logger log = LoggerFactory.getLogger(PendingPaymentCanceller.class);
    private final OrderService orders;
    private final Duration timeout;

    PendingPaymentCanceller(OrderService orders, @Value("${app.orders.payment-timeout:PT30M}") Duration timeout) {
        this.orders = orders; this.timeout = timeout;
    }

    @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT1M")
    void run() {
        for (String code : orders.expiredPendingPayment(Instant.now().minus(timeout))) {
            try {
                orders.changeStatus(code, OrderStatus.CANCELLED, "Quá hạn thanh toán", "system");
            } catch (RuntimeException e) {
                log.warn("Không hủy được đơn {}: {}", code, e.getMessage());
            }
        }
    }
}
