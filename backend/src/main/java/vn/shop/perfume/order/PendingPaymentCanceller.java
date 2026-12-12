package vn.shop.perfume.order;

import java.time.Duration;
import java.time.Instant;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Hủy đơn PENDING_PAYMENT quá hạn và trả kho (đơn trả trước khách bỏ dở sẽ giữ kho mãi nếu không hủy).
 * Mặc định BẬT; tắt bằng ORDER_AUTO_CANCEL=false. Hạn: ORDER_PAYMENT_TIMEOUT (30 phút),
 * chuyển khoản đối soát tay ORDER_BANK_TRANSFER_TIMEOUT (24 giờ).
 * ShedLock bảo đảm chỉ 1 instance chạy; changeStatus khóa dòng + kiểm tra trạng thái nên chạy lại cũng an toàn.
 */
@Component
@ConditionalOnProperty(name = "app.orders.auto-cancel.enabled", havingValue = "true")
class PendingPaymentCanceller {
    private static final Logger log = LoggerFactory.getLogger(PendingPaymentCanceller.class);
    private final OrderService orders;
    private final Duration timeout;
    private final Duration bankTimeout;

    PendingPaymentCanceller(OrderService orders, @Value("${app.orders.payment-timeout:PT30M}") Duration timeout,
                            @Value("${app.orders.bank-transfer-timeout:PT24H}") Duration bankTimeout) {
        this.orders = orders; this.timeout = timeout; this.bankTimeout = bankTimeout;
    }

    @Scheduled(fixedDelayString = "${app.orders.auto-cancel.interval:PT5M}", initialDelayString = "PT1M")
    @SchedulerLock(name = "pendingPaymentCanceller", lockAtMostFor = "PT4M", lockAtLeastFor = "PT30S")
    void run() {
        for (String code : orders.expiredPendingPayment(Instant.now().minus(timeout), Instant.now().minus(bankTimeout))) {
            try {
                orders.changeStatus(code, OrderStatus.CANCELLED, "Quá hạn thanh toán", "system");
            } catch (RuntimeException e) {
                log.warn("Không hủy được đơn {}: {}", code, e.getMessage());
            }
        }
    }
}
