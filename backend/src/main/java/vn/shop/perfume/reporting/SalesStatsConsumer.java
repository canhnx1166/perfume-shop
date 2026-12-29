package vn.shop.perfume.reporting;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Consumer thứ hai của topic sự kiện, group riêng nên có vị trí đọc riêng: n8n lỗi không làm thống kê chậm theo.
 *
 * <p>Kafka giao "ít nhất một lần" và outbox có thể gửi lại sai thứ tự, nên không cộng dồn kiểu {@code count + 1}.
 * Mỗi sự kiện ghi đè đúng phần của nó trên dòng của đơn (upsert), xử lý lại bao nhiêu lần cũng ra một kết quả.
 */
@Component
@ConditionalOnProperty("app.kafka.enabled")
class SalesStatsConsumer {
    private final JdbcClient jdbc;
    private final JsonMapper json;

    SalesStatsConsumer(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @KafkaListener(id = "perfume-sales-stats", topics = "${app.kafka.topic}")
    void on(ConsumerRecord<String, String> rec) {
        JsonNode message = json.readTree(rec.value());
        JsonNode data = message.path("data");
        OffsetDateTime at = Instant.ofEpochMilli(rec.timestamp()).atOffset(ZoneOffset.UTC);
        switch (message.path("event").asString()) {
            case "order.placed" -> placed(rec.key(), at, data);
            case "order.paid" -> paid(rec.key(), at, data.path("amount").asLong());
            case "order.cancelled" -> cancelled(rec.key(), at);
            default -> { } // sự kiện khác (hàng sắp hết, thanh toán lỗi) không ảnh hưởng thống kê
        }
    }

    // LEAST của PostgreSQL bỏ qua NULL: gửi trùng thì giữ giờ của lần đầu
    private void placed(String code, OffsetDateTime at, JsonNode data) {
        int units = 0;
        for (JsonNode item : data.path("items")) units += item.path("qty").asInt();
        jdbc.sql("""
                INSERT INTO order_event_stats AS s (order_code, placed_at, units, total) VALUES (:c, :at, :u, :t)
                ON CONFLICT (order_code) DO UPDATE SET placed_at = LEAST(s.placed_at, EXCLUDED.placed_at),
                    units = EXCLUDED.units, total = EXCLUDED.total""")
                .param("c", code).param("at", at).param("u", units).param("t", data.path("total").asLong()).update();
    }

    private void paid(String code, OffsetDateTime at, long amount) {
        jdbc.sql("""
                INSERT INTO order_event_stats AS s (order_code, paid_at, paid_amount) VALUES (:c, :at, :a)
                ON CONFLICT (order_code) DO UPDATE SET paid_at = LEAST(s.paid_at, EXCLUDED.paid_at),
                    paid_amount = EXCLUDED.paid_amount""")
                .param("c", code).param("at", at).param("a", amount).update();
    }

    private void cancelled(String code, OffsetDateTime at) {
        jdbc.sql("""
                INSERT INTO order_event_stats AS s (order_code, cancelled_at) VALUES (:c, :at)
                ON CONFLICT (order_code) DO UPDATE SET cancelled_at = LEAST(s.cancelled_at, EXCLUDED.cancelled_at)""")
                .param("c", code).param("at", at).update();
    }
}
