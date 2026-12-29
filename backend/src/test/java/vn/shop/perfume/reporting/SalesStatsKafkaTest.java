package vn.shop.perfume.reporting;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterAll;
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

/** Consumer thống kê với Kafka thật, trong lúc n8n lỗi liên tục: hai group không ảnh hưởng nhau. */
@Testcontainers(disabledWithoutDocker = true)
class SalesStatsKafkaTest extends AbstractIntegrationTest {
    static final String TOPIC = "perfume.shop-events";
    static final HttpServer BROKEN_N8N = brokenN8n();

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka-native:4.4.0");

    static HttpServer brokenN8n() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            s.createContext("/", ex -> { ex.sendResponseHeaders(500, -1); ex.close(); });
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
        r.add("app.n8n.webhook-url", () -> "http://127.0.0.1:" + BROKEN_N8N.getAddress().getPort() + "/");
    }

    @AfterAll
    static void stop() { BROKEN_N8N.stop(0); }

    @Value("${local.server.port}") int port;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;
    @Autowired KafkaTemplate<String, String> kafka;
    final HttpClient http = HttpClient.newHttpClient();

    JsonNode call(String method, String path, String token, Object body) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json").header("Idempotency-Key", UUID.randomUUID().toString())
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        if (token != null) b.header("Authorization", "Bearer " + token);
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).as(method + " " + path + ": " + r.body()).isBetween(200, 299);
        return json.readTree(r.body());
    }

    void send(String code, String body) throws Exception { kafka.send(TOPIC, code, body).get(); }

    static String placed(String code, int qty, long total) {
        return "{\"event\":\"order.placed\",\"data\":{\"code\":\"" + code + "\",\"total\":" + total
                + ",\"items\":[{\"sku\":\"S\",\"qty\":" + qty + "}]}}";
    }

    long count(String where) {
        return jdbc.sql("SELECT count(*) FROM order_event_stats WHERE " + where).query(Long.class).single();
    }

    static void await(String what, BooleanSupplier ok) throws InterruptedException {
        long end = System.nanoTime() + 30_000_000_000L;
        while (!ok.getAsBoolean()) {
            assertThat(System.nanoTime()).as(what).isLessThan(end);
            Thread.sleep(100);
        }
    }

    @Test
    void countsEachOrderOnceDespiteDuplicatesWrongOrderAndBrokenN8n() throws Exception {
        // 1. đơn thật qua API -> outbox -> Kafka -> thống kê
        String sku = jdbc.sql("SELECT sku FROM product_variants WHERE stock_qty > 20 LIMIT 1").query(String.class).single();
        String real = call("POST", "/api/v1/orders", null, Map.of("items", List.of(Map.of("sku", sku, "qty", 2)),
                "customerName", "Stats Test", "customerPhone", "0912345678", "paymentMethod", "COD",
                "shippingAddress", Map.of("line1", "1 Test", "province", "Hà Nội"))).get("code").asString();
        await("đơn qua API vào thống kê", () -> count("order_code = '" + real + "' AND units = 2") == 1);

        // 2. gửi trùng ba lần, có cả thanh toán trùng
        for (int i = 0; i < 3; i++) send("ST-DUP", placed("ST-DUP", 3, 500_000));
        for (int i = 0; i < 2; i++) send("ST-DUP", "{\"event\":\"order.paid\",\"data\":{\"code\":\"ST-DUP\",\"amount\":500000}}");
        // 3. hủy tới trước đặt
        send("ST-REV", "{\"event\":\"order.cancelled\",\"data\":{\"code\":\"ST-REV\"}}");
        send("ST-REV", placed("ST-REV", 1, 200_000));
        // 4. bản tin hỏng và sự kiện không liên quan không chặn bản tin sau (cùng khóa = cùng partition)
        send("ST-LAST", "không phải JSON");
        send("ST-LAST", "{\"event\":\"inventory.low_stock\",\"data\":{\"sku\":\"ST-LAST\"}}");
        send("ST-LAST", placed("ST-LAST", 1, 100_000));
        await("xử lý hết", () -> count("order_code = 'ST-LAST' AND placed_at IS NOT NULL") == 1
                && count("order_code = 'ST-REV' AND placed_at IS NOT NULL AND cancelled_at IS NOT NULL") == 1
                && count("order_code = 'ST-DUP' AND paid_at IS NOT NULL") == 1);

        long realTotal = jdbc.sql("SELECT total FROM order_event_stats WHERE order_code = :c").param("c", real).query(Long.class).single();
        String token = call("POST", "/api/v1/auth/login", null,
                Map.of("email", "admin@test.local", "password", "admin-password-123")).get("accessToken").asString();
        JsonNode days = call("GET", "/api/v1/admin/reports/kafka-sales?days=2", token, null);
        long[] sum = new long[7];
        String[] fields = {"placed", "units", "placedAmount", "paid", "paidAmount", "cancelled", "cancelledAmount"};
        for (JsonNode d : days) for (int i = 0; i < fields.length; i++) sum[i] += d.get(fields[i]).asLong();
        assertThat(sum).containsExactly(4, 7, realTotal + 800_000, 1, 500_000, 1, 200_000);

        // khách không đăng nhập không xem được
        assertThat(http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/admin/reports/kafka-sales")).build(),
                HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(401);
    }
}
