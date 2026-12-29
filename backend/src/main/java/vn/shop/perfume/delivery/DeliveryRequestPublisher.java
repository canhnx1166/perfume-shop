package vn.shop.perfume.delivery;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.json.JsonMapper;
import vn.shop.perfume.order.OrderDtos.OrderView;
import vn.shop.perfume.order.OrderEvents.OrderCancelled;
import vn.shop.perfume.order.OrderEvents.OrderStatusChanged;
import vn.shop.perfume.order.OrderService;
import vn.shop.perfume.order.OrderStatus;
import vn.shop.perfume.order.PaymentStatus;
import vn.shop.perfume.shared.SimulatedOrders;

/**
 * Chiều đi: đơn thử vừa xác nhận thì nhờ dịch vụ giao hàng tạo vận đơn; đơn bị hủy thì báo hủy vận đơn.
 * Kafka lỗi thì sự kiện nằm lại outbox và được gửi lại theo lịch (KafkaEventPublisher.resubmitFailed).
 * Không gửi tên, SĐT, địa chỉ khách vì dịch vụ giả lập không cần.
 */
@Component
@ConditionalOnProperty("app.kafka.enabled")
class DeliveryRequestPublisher {
    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;
    private final OrderService orders;
    private final SimulatedOrders simulated;
    private final CircuitBreaker cb;

    DeliveryRequestPublisher(KafkaTemplate<String, String> kafka, JsonMapper json, OrderService orders,
                             SimulatedOrders simulated, CircuitBreakerRegistry cbs) {
        this.kafka = kafka;
        this.json = json;
        this.orders = orders;
        this.simulated = simulated;
        this.cb = cbs.circuitBreaker("kafka");
    }

    @Async
    @TransactionalEventListener
    void on(OrderStatusChanged e) throws Exception {
        if (e.to() == OrderStatus.CONFIRMED) publish("delivery.requested", e.code());
    }

    @Async
    @TransactionalEventListener
    void on(OrderCancelled e) throws Exception { publish("delivery.cancelled", e.code()); }

    private void publish(String event, String code) throws Exception {
        OrderView o = orders.adminGet(code);
        if (!simulated.matches(o.note())) return;
        long cod = o.paymentStatus() == PaymentStatus.PAID ? 0 : o.total();
        String body = json.writeValueAsString(Map.of("event", event, "data", Map.of("code", code, "codAmount", cod)));
        cb.executeCallable(() -> kafka.send(DeliveryConfig.REQUESTS, code, body).get(15, TimeUnit.SECONDS));
    }
}
