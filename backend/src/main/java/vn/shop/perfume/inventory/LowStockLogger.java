package vn.shop.perfume.inventory;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/** Tạm thời chỉ log. Sprint 3: thay bằng @ApplicationModuleListener gửi webhook n8n (outbox). */
@Component
class LowStockLogger {
    private static final Logger log = LoggerFactory.getLogger(LowStockLogger.class);

    @TransactionalEventListener
    void on(LowStockDetected e) {
        log.warn("LOW STOCK sku={} stock={} threshold={}", e.sku(), e.stockQty(), e.threshold());
    }
}
