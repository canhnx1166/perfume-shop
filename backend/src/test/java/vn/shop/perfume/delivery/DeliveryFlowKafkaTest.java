package vn.shop.perfume.delivery;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BooleanSupplier;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.shop.perfume.AbstractIntegrationTest;

/** Shop <-> đơn vị giao hàng qua Kafka thật (test đóng vai đơn vị giao hàng), rồi mời đánh giá qua n8n giả. */
@Testcontainers(disabledWithoutDocker = true)
class DeliveryFlowKafkaTest extends AbstractIntegrationTest {
    static final ConcurrentLinkedQueue<String> N8N_RECEIVED = new ConcurrentLinkedQueue<>();
    static final HttpServer N8N = n8n();

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka-native:4.4.0");

    static HttpServer n8n() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            s.createContext("/", ex -> {
                N8N_RECEIVED.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                ex.sendResponseHeaders(200, -1);
                ex.close();
            });
            s.start();
            return s;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        r.add("app.kafka.enabled", () -> "true");
        r.add("app.n8n.webhook-url", () -> "http://127.0.0.1:" + N8N.getAddress().getPort() + "/");
        r.add("app.review-invite.test-delay", () -> "PT1S");
        r.add("app.review-invite.check-interval", () -> "PT1S");
    }

    @AfterAll
    static void stop() { N8N.stop(0); }

    @Value("${local.server.port}") int port;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;
    @Autowired KafkaTemplate<String, String> kafka;
    final HttpClient http = HttpClient.newHttpClient();
    String admin;
    String sku;

    @BeforeEach
    void setUp() throws Exception {
        admin = call("POST", "/api/v1/auth/login", Map.of("email", "admin@test.local", "password", "admin-password-123"))
                .get("accessToken").asString();
        sku = jdbc.sql("SELECT sku FROM product_variants WHERE stock_qty > 20 ORDER BY sku LIMIT 1").query(String.class).single();
    }

    JsonNode call(String method, String path, Object body) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json").header("Idempotency-Key", UUID.randomUUID().toString())
                .method(method, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        if (admin != null && path.contains("/admin/")) b.header("Authorization", "Bearer " + admin);
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).as(method + " " + path + ": " + r.body()).isBetween(200, 299);
        return json.readTree(r.body());
    }

    /** Đặt đơn COD rồi admin xác nhận. */
    String confirmedOrder(String note, String email) throws Exception {
        Map<String, Object> req = new HashMap<>(Map.of("items", List.of(Map.of("sku", sku, "qty", 1)),
                "customerName", "Delivery Test", "customerPhone", "0912345678", "paymentMethod", "COD",
                "shippingAddress", Map.of("line1", "1 Test", "province", "Hà Nội"), "note", note));
        if (email != null) req.put("customerEmail", email);
        String code = call("POST", "/api/v1/orders", req).get("code").asString();
        status(code, "CONFIRMED");
        return code;
    }

    void status(String code, String next) throws Exception {
        call("PATCH", "/api/v1/admin/orders/" + code + "/status", Map.of("status", next));
    }

    void carrierSays(String code, String status) throws Exception {
        kafka.send(DeliveryConfig.UPDATES, code, "{\"event\":\"delivery.status\",\"data\":{\"code\":\"" + code
                + "\",\"trackingNo\":\"GH-1\",\"status\":\"" + status + "\"}}").get();
    }

    String statusOf(String code) {
        return jdbc.sql("SELECT status FROM orders WHERE code = :c").param("c", code).query(String.class).single();
    }

    List<String> history(String code) {
        return jdbc.sql("SELECT to_status FROM order_status_history h JOIN orders o ON o.id = h.order_id WHERE o.code = :c ORDER BY h.id")
                .param("c", code).query(String.class).list();
    }

    int stock() {
        return jdbc.sql("SELECT stock_qty FROM product_variants WHERE sku = :s").param("s", sku).query(Integer.class).single();
    }

    /** Các yêu cầu shop đã gửi cho đơn vị giao hàng, dạng "mã đơn event". */
    List<String> requests() {
        try (var c = new KafkaConsumer<String, String>(Map.of("bootstrap.servers", KAFKA.getBootstrapServers(),
                "group.id", UUID.randomUUID().toString(), "auto.offset.reset", "earliest"),
                new StringDeserializer(), new StringDeserializer())) {
            c.subscribe(List.of(DeliveryConfig.REQUESTS));
            var out = new java.util.ArrayList<String>();
            for (int i = 0; i < 12; i++) {
                c.poll(Duration.ofMillis(300)).forEach(r -> out.add(r.key() + " " + json.readTree(r.value()).path("event").asString()));
            }
            return out;
        }
    }

    static long invites(String code) {
        return N8N_RECEIVED.stream().filter(b -> b.contains("review.invite") && b.contains(code)).count();
    }

    static void await(String what, BooleanSupplier ok) throws InterruptedException {
        long end = System.nanoTime() + 30_000_000_000L;
        while (!ok.getAsBoolean()) {
            assertThat(System.nanoTime()).as(what).isLessThan(end);
            Thread.sleep(100);
        }
    }

    @Test
    void simulatedOrderGoesThroughEvenWhenDeliveredArrivesFirst() throws Exception {
        int before = stock();
        String code = confirmedOrder("giao giờ hành chính #giaothu", "khach@test.local");
        await("shop nhờ giao hàng", () -> requests().contains(code + " delivery.requested"));

        carrierSays(code, "DELIVERED");   // tới trước
        carrierSays(code, "SHIPPING");    // tới sau
        carrierSays(code, "DELIVERED");   // trùng
        await("đơn đã giao", () -> statusOf(code).equals("DELIVERED"));
        await("khách được mời đánh giá", () -> invites(code) == 1);
        assertThat(N8N_RECEIVED).anyMatch(b -> b.contains("review.invite") && b.contains(code)
                && b.contains("khach@test.local") && b.contains("/don-hang?code=" + code));

        Thread.sleep(3000);
        assertThat(history(code)).as("không đi lùi, không lặp").containsExactly("NEW", "CONFIRMED", "SHIPPING", "DELIVERED");
        assertThat(stock()).as("trừ kho đúng một lần").isEqualTo(before - 1);
        assertThat(invites(code)).as("một thư mỗi đơn").isEqualTo(1);
    }

    @Test
    void realOrdersAreNeverTouched() throws Exception {
        String real = confirmedOrder("giao buổi sáng", "that@test.local");
        carrierSays(real, "DELIVERED");
        carrierSays("KHONG-CO", "DELIVERED");
        // đơn thử đặt sau dùng làm mốc: khi nó xong thì các tin trước đã được xử lý hoặc bị bỏ qua
        String test = confirmedOrder("#giaothu", null);
        for (int i = 0; i < 3; i++) carrierSays(test, "DELIVERED");
        await("đơn thử đã giao", () -> statusOf(test).equals("DELIVERED"));
        // shop tự giao đơn thật bằng tay như trước nay
        status(real, "SHIPPING");
        status(real, "DELIVERED");
        await("đơn thử không có email thì bỏ qua", () -> jdbc.sql("SELECT count(*) FROM review_invites WHERE order_code = :c AND status = 'SKIPPED'")
                .param("c", test).query(Long.class).single() == 1);
        Thread.sleep(3000);
        assertThat(history(real)).containsExactly("NEW", "CONFIRMED", "SHIPPING", "DELIVERED");
        assertThat(jdbc.sql("SELECT changed_by FROM order_status_history h JOIN orders o ON o.id = h.order_id WHERE o.code = :c")
                .param("c", real).query(String.class).list()).doesNotContain("giao hàng");
        assertThat(requests()).noneMatch(r -> r.startsWith(real));
        assertThat(invites(real) + invites(test)).isZero();
    }

    @Test
    void cancelledOrderIsNotRevivedByTheCarrier() throws Exception {
        String code = confirmedOrder("#giaothu", null);
        status(code, "CANCELLED");
        await("báo hủy cho đơn vị giao hàng", () -> requests().contains(code + " delivery.cancelled"));
        carrierSays(code, "SHIPPING");
        carrierSays(code, "DELIVERED");
        Thread.sleep(3000);
        assertThat(statusOf(code)).isEqualTo("CANCELLED");
    }
}
