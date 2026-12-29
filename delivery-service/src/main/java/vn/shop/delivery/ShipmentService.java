package vn.shop.delivery;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Nhận yêu cầu giao hàng, tạo vận đơn, rồi theo giờ báo "đang giao" và "đã giao" về cho shop. */
@Service
class ShipmentService {
    static final String REQUESTS = "perfume.delivery-requests";
    static final String UPDATES = "perfume.delivery-updates";
    private static final Logger log = LoggerFactory.getLogger(ShipmentService.class);

    private final JdbcClient jdbc;
    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;
    private final Duration pickupDelay;
    private final Duration transitDelay;

    ShipmentService(JdbcClient jdbc, KafkaTemplate<String, String> kafka, JsonMapper json,
                    @Value("${delivery.pickup-delay}") Duration pickupDelay,
                    @Value("${delivery.transit-delay}") Duration transitDelay) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.json = json;
        this.pickupDelay = pickupDelay;
        this.transitDelay = transitDelay;
    }

    @KafkaListener(topics = REQUESTS)
    void on(ConsumerRecord<String, String> rec) {
        JsonNode message = json.readTree(rec.value());
        JsonNode data = message.path("data");
        String code = data.path("code").asString();
        switch (message.path("event").asString()) {
            case "delivery.requested" -> create(code, data.path("codAmount").asLong(), "CREATED", OffsetDateTime.now().plus(pickupDelay));
            case "delivery.cancelled" -> cancel(code);
            default -> log.warn("Không hiểu yêu cầu: {}", message.path("event").asString());
        }
    }

    private void create(String code, long cod, String status, OffsetDateTime nextAt) {
        String tracking = "GH-" + code;
        try {
            jdbc.sql("INSERT INTO shipments(order_code, tracking_no, cod_amount, status, next_at) VALUES (:c, :t, :cod, :s, :n)")
                    .param("c", code).param("t", tracking).param("cod", cod).param("s", status).param("n", nextAt).update();
            log.info("Vận đơn {} [{}] cho đơn {}, thu hộ {}đ", tracking, status, code, cod);
        } catch (DuplicateKeyException e) {
            log.info("Đơn {} đã có vận đơn, bỏ qua yêu cầu trùng", code);
        }
    }

    /** Chỉ hủy được khi chưa lấy hàng. Tin hủy tới trước tin tạo thì ghi sẵn vận đơn CANCELLED để tin tạo bị bỏ qua. */
    private void cancel(String code) {
        int n = jdbc.sql("UPDATE shipments SET status = 'CANCELLED', next_at = NULL WHERE order_code = :c AND status = 'CREATED'")
                .param("c", code).update();
        if (n > 0) log.info("Đã hủy vận đơn của đơn {}", code);
        else create(code, 0, "CANCELLED", null);
    }

    private record Shipment(String orderCode, String trackingNo, String status) {}

    @Scheduled(fixedDelay = 2000)
    void advance() throws Exception {
        List<Shipment> due = jdbc.sql("SELECT order_code, tracking_no, status FROM shipments WHERE next_at <= :now ORDER BY next_at")
                .param("now", OffsetDateTime.now()).query(Shipment.class).list();
        for (Shipment s : due) {
            boolean picked = s.status().equals("CREATED");
            String next = picked ? "SHIPPING" : "DELIVERED";
            // Gửi xong mới ghi DB: Kafka lỗi hoặc app tắt giữa chừng thì lần sau gửi lại, shop tự bỏ qua tin trùng
            kafka.send(UPDATES, s.orderCode(), json.writeValueAsString(Map.of("event", "delivery.status",
                    "data", Map.of("code", s.orderCode(), "trackingNo", s.trackingNo(), "status", next)))).get(15, TimeUnit.SECONDS);
            jdbc.sql("UPDATE shipments SET status = :next, next_at = :n WHERE order_code = :c AND status = :old")
                    .param("next", next).param("n", picked ? OffsetDateTime.now().plus(transitDelay) : null)
                    .param("c", s.orderCode()).param("old", s.status()).update();
            log.info("Đơn {} -> {}", s.orderCode(), next);
        }
    }
}
