package vn.shop.risk;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Nhiều đơn COD cùng số điện thoại trong thời gian ngắn thì gửi cảnh báo về shop. Chỉ cảnh báo, không quyết định gì.
 *
 * <p>Tính theo giờ ĐẶT đơn chứ không theo giờ nhận tin: đọc lại topic cũ hoặc Kafka vừa sống lại, tin về dồn một lúc
 * vẫn không báo nhầm.
 */
@Component
class RepeatedCodDetector {
    static final String ALERTS = "perfume.order-alerts";
    private static final Logger log = LoggerFactory.getLogger(RepeatedCodDetector.class);

    private final JdbcClient jdbc;
    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;
    private final int threshold;
    private final Duration window;

    RepeatedCodDetector(JdbcClient jdbc, KafkaTemplate<String, String> kafka, JsonMapper json,
                        @Value("${risk.threshold}") int threshold, @Value("${risk.window}") Duration window) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.json = json;
        this.threshold = threshold;
        this.window = window;
    }

    private record Placed(String orderCode, OffsetDateTime placedAt) {}

    @KafkaListener(topics = "perfume.shop-events")
    void on(ConsumerRecord<String, String> rec) throws Exception {
        JsonNode message = json.readTree(rec.value());
        JsonNode data = message.path("data");
        if (!"order.placed".equals(message.path("event").asString()) || !"COD".equals(data.path("paymentMethod").asString())) return;

        // Tin cũ chưa có placedAt thì dùng giờ bản tin. Cắt còn mili giây vì DB không giữ nano giây, so sánh sẽ lệch
        Instant at = (data.hasNonNull("placedAt") ? Instant.parse(data.path("placedAt").asString())
                : Instant.ofEpochMilli(rec.timestamp())).truncatedTo(ChronoUnit.MILLIS);
        String phone = hash(data.path("customerPhone").asString());
        jdbc.sql("MERGE INTO cod_orders(order_code, phone_hash, placed_at) KEY(order_code) VALUES (:c, :p, :at)")
                .param("c", data.path("code").asString()).param("p", phone).param("at", at.atOffset(ZoneOffset.UTC)).update();

        // Các partition không giữ thứ tự với nhau, đơn này có thể tới muộn: xét lại cả những đơn đặt ngay sau nó
        List<Placed> orders = jdbc.sql("""
                SELECT order_code, placed_at FROM cod_orders
                WHERE phone_hash = :p AND placed_at > :from AND placed_at < :to ORDER BY placed_at""")
                .param("p", phone).param("from", at.minus(window).atOffset(ZoneOffset.UTC))
                .param("to", at.plus(window).atOffset(ZoneOffset.UTC)).query(Placed.class).list();
        for (Placed o : orders) {
            if (o.placedAt().toInstant().isBefore(at)) continue;
            long count = orders.stream().filter(x -> !x.placedAt().isAfter(o.placedAt())
                    && x.placedAt().isAfter(o.placedAt().minus(window))).count();
            if (count >= threshold) alert(o.orderCode(), count);
        }
    }

    private void alert(String code, long count) throws Exception {
        String body = json.writeValueAsString(Map.of("event", "order.suspicious", "data",
                Map.of("code", code, "rule", "COD_SAME_PHONE", "orderCount", count, "windowMinutes", window.toMinutes())));
        // Lỗi thì ném ra: consumer đọc lại tin này, shop tự bỏ qua cảnh báo trùng
        kafka.send(ALERTS, code, body).get(15, TimeUnit.SECONDS);
        log.info("Cảnh báo đơn {}: đơn COD thứ {} cùng số điện thoại trong {} phút", code, count, window.toMinutes());
    }

    @Scheduled(fixedDelay = 3_600_000)
    void forgetOldOrders() {
        jdbc.sql("DELETE FROM cod_orders WHERE placed_at < :t").param("t", OffsetDateTime.now().minusDays(1)).update();
    }

    /** 0912... và +84912... là một số. */
    private static String hash(String phone) throws Exception {
        String normalized = phone.startsWith("+84") ? "0" + phone.substring(3) : phone;
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(normalized.getBytes(StandardCharsets.UTF_8)));
    }
}
