package vn.shop.perfume.integration;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.json.JsonMapper;
import vn.shop.perfume.inventory.LowStockDetected;
import vn.shop.perfume.order.OrderEvents.OrderCancelled;
import vn.shop.perfume.order.OrderEvents.OrderPaid;
import vn.shop.perfume.order.OrderEvents.OrderPaymentFailed;
import vn.shop.perfume.order.OrderEvents.OrderPlaced;
import vn.shop.perfume.order.OrderEvents.OrderStatusChanged;
import vn.shop.perfume.order.OrderStatus;
import vn.shop.perfume.review.ReviewInviteDue;

/**
 * Phát sự kiện đơn hàng / hàng sắp hết lên Kafka sau khi transaction commit, dùng event_publication làm outbox:
 * Kafka tắt thì đơn vẫn đặt được, sự kiện nằm lại trong PostgreSQL và được gửi lại theo lịch.
 *
 * <p>Cố ý dùng @Async + @TransactionalEventListener thay cho @ApplicationModuleListener: bản sau mở thêm một
 * transaction, giữ kết nối DB suốt lúc chờ Kafka, Kafka treo thì có thể cạn pool của luồng đặt hàng.
 */
@Component
@ConditionalOnProperty("app.kafka.enabled")
class KafkaEventPublisher {
    /** Nội dung bản tin, cùng dạng JSON với webhook n8n. */
    record Message(String event, Object data) {}

    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;
    private final FailedEventPublications failed;
    private final CircuitBreaker cb;
    private final String topic;
    private final Duration resubmitMinAge;

    KafkaEventPublisher(KafkaTemplate<String, String> kafka, JsonMapper json, FailedEventPublications failed,
                        CircuitBreakerRegistry cbs, @Value("${app.kafka.topic}") String topic,
                        @Value("${app.kafka.resubmit-min-age}") Duration resubmitMinAge) {
        this.kafka = kafka;
        this.json = json;
        this.failed = failed;
        this.cb = cbs.circuitBreaker("kafka");
        this.topic = topic;
        this.resubmitMinAge = resubmitMinAge;
    }

    @Async
    @TransactionalEventListener
    void on(OrderPlaced e) throws Exception { publish("order.placed", e.code(), e); }

    @Async
    @TransactionalEventListener
    void on(OrderPaid e) throws Exception { publish("order.paid", e.code(), e); }

    @Async
    @TransactionalEventListener
    void on(OrderPaymentFailed e) throws Exception { publish("order.payment_failed", e.code(), e); }

    @Async
    @TransactionalEventListener
    void on(OrderCancelled e) throws Exception { publish("order.cancelled", e.code(), e); }

    @Async
    @TransactionalEventListener
    void on(OrderStatusChanged e) throws Exception {
        if (e.to() == OrderStatus.DELIVERED) publish("order.delivered", e.code(), Map.of("code", e.code()));
    }

    @Async
    @TransactionalEventListener
    void on(ReviewInviteDue e) throws Exception { publish("review.invite", e.code(), e); }

    @Async
    @TransactionalEventListener
    void on(LowStockDetected e) throws Exception { publish("inventory.low_stock", e.sku(), e); }

    /** Chờ Kafka xác nhận đã ghi; lỗi thì ném ra để outbox đánh dấu FAILED. */
    private void publish(String event, String key, Object data) throws Exception {
        String body = json.writeValueAsString(new Message(event, data));
        cb.executeCallable(() -> kafka.send(topic, key, body).get(15, TimeUnit.SECONDS));
    }

    /** Gửi lại các sự kiện đã lỗi, không phải đợi khởi động lại ứng dụng. */
    @Scheduled(fixedDelayString = "${app.kafka.resubmit-interval}", initialDelayString = "${app.kafka.resubmit-interval}")
    @SchedulerLock(name = "kafkaResubmitFailed", lockAtMostFor = "PT5M")
    void resubmitFailed() {
        failed.resubmit(ResubmissionOptions.defaults().withMinAge(resubmitMinAge));
    }
}
