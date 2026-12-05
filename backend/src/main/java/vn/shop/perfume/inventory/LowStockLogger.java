package vn.shop.perfume.inventory;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Nghe LowStockDetected qua Event Publication Registry: chạy bất đồng bộ sau khi transaction xuất kho commit,
 * sự kiện được lưu trong event_publication nên không mất nếu ứng dụng tắt giữa chừng.
 */
@Component
class LowStockLogger {
    private static final Logger log = LoggerFactory.getLogger(LowStockLogger.class);

    @ApplicationModuleListener
    void on(LowStockDetected e) {
        log.warn("LOW STOCK sku={} stock={} threshold={}", e.sku(), e.stockQty(), e.threshold());
    }
}
