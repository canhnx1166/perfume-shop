package vn.shop.perfume.integration;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import vn.shop.perfume.inventory.LowStockDetected;
import vn.shop.perfume.order.OrderEvents.OrderCancelled;
import vn.shop.perfume.order.OrderEvents.OrderPaid;
import vn.shop.perfume.order.OrderEvents.OrderPaymentFailed;
import vn.shop.perfume.order.OrderEvents.OrderPlaced;

/**
 * Đẩy sự kiện đơn hàng và hàng sắp hết sang n8n (ví dụ: nhắn Telegram/Zalo cho shop, ghi Google Sheet).
 * Chỉ bật khi có N8N_WEBHOOK_URL và Kafka tắt (Kafka bật thì {@link KafkaN8nConsumer} gửi thay, tránh báo hai lần).
 * Chạy qua Event Publication Registry: gửi lỗi (sau retry) thì sự kiện vẫn ở trạng thái chưa hoàn tất và được
 * gửi lại khi khởi động lại, không mất thông báo.
 */
@Component
@ConditionalOnExpression("'${app.n8n.webhook-url:}' != '' and !${app.kafka.enabled:false}")
class N8nOrderWebhook {
    private final N8nClient n8n;

    N8nOrderWebhook(N8nClient n8n) { this.n8n = n8n; }

    @ApplicationModuleListener
    void on(OrderPlaced e) { n8n.send("order.placed", e.code(), e); }

    @ApplicationModuleListener
    void on(OrderPaid e) { n8n.send("order.paid", e.code(), e); }

    @ApplicationModuleListener
    void on(OrderPaymentFailed e) { n8n.send("order.payment_failed", e.code(), e); }

    @ApplicationModuleListener
    void on(OrderCancelled e) { n8n.send("order.cancelled", e.code(), e); }

    @ApplicationModuleListener
    void on(LowStockDetected e) { n8n.send("inventory.low_stock", e.sku(), e); }
}
