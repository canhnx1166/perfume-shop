package vn.shop.perfume.integration;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Đọc sự kiện từ Kafka rồi báo sang n8n (Telegram/email). n8n lỗi thì ném ra để {@link KafkaConfig} thử lại.
 * Kafka giao "ít nhất một lần": hiếm khi shop có thể nhận trùng một thông báo.
 */
@Component
@ConditionalOnExpression("${app.kafka.enabled:false} and '${app.n8n.webhook-url:}' != ''")
class KafkaN8nConsumer {
    private final N8nClient n8n;
    private final JsonMapper json;

    KafkaN8nConsumer(N8nClient n8n, JsonMapper json) {
        this.n8n = n8n;
        this.json = json;
    }

    @KafkaListener(id = "perfume-n8n", topics = "${app.kafka.topic}")
    void on(ConsumerRecord<String, String> rec) {
        JsonNode message = json.readTree(rec.value());
        String event = message.path("event").asString();
        if ("order.delivered".equals(event)) return;   // chỉ dành cho lịch mời đánh giá, n8n không cần
        n8n.send(event, rec.key(), message.path("data"));
    }
}
