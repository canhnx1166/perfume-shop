package vn.shop.perfume.risk;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Nhận cảnh báo từ risk-service và lưu lại cho admin xem. Tin trùng ghi đè cùng một dòng. */
@Component
@ConditionalOnProperty("app.kafka.enabled")
class OrderAlertConsumer {
    static final String ALERTS = "perfume.order-alerts";
    private static final Logger log = LoggerFactory.getLogger(OrderAlertConsumer.class);
    private final JdbcClient jdbc;
    private final JsonMapper json;

    OrderAlertConsumer(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @KafkaListener(id = "perfume-order-alerts", topics = ALERTS)
    void on(ConsumerRecord<String, String> rec) {
        JsonNode data = json.readTree(rec.value()).path("data");
        String code = data.path("code").asString();
        int saved = jdbc.sql("""
                INSERT INTO order_alerts AS a (order_code, rule, order_count, window_minutes)
                SELECT code, :rule, :n, :w FROM orders WHERE code = :c
                ON CONFLICT (order_code, rule) DO UPDATE SET order_count = GREATEST(a.order_count, EXCLUDED.order_count)""")
                .param("c", code).param("rule", data.path("rule").asString())
                .param("n", data.path("orderCount").asInt()).param("w", data.path("windowMinutes").asInt()).update();
        if (saved == 0) log.warn("Bỏ qua cảnh báo của đơn không tồn tại {}", code);
        else log.warn("Đơn {} có dấu hiệu bất thường: {}", code, data.path("rule").asString());
    }

    @Configuration
    @ConditionalOnProperty("app.kafka.enabled")
    static class Topics {
        @Bean
        NewTopic orderAlertsTopic() { return TopicBuilder.name(ALERTS).partitions(3).replicas(1).build(); }

        @Bean
        NewTopic orderAlertsDeadLetterTopic() { return TopicBuilder.name(ALERTS + "-dlt").partitions(3).replicas(1).build(); }
    }
}
