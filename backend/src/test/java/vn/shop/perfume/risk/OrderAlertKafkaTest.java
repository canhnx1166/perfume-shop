package vn.shop.perfume.risk;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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

/** Cảnh báo từ Kafka hiện cho admin, không đổi trạng thái đơn, tự hết khi đơn được xử lý. */
@Testcontainers(disabledWithoutDocker = true)
class OrderAlertKafkaTest extends AbstractIntegrationTest {
    @Container
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka-native:4.4.0");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        r.add("app.kafka.enabled", () -> "true");
    }

    @Value("${local.server.port}") int port;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;
    @Autowired KafkaTemplate<String, String> kafka;
    final HttpClient http = HttpClient.newHttpClient();
    String token;

    HttpResponse<String> raw(String method, String path, Object body) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json").header("Idempotency-Key", UUID.randomUUID().toString())
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        if (token != null) b.header("Authorization", "Bearer " + token);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    JsonNode call(String method, String path, Object body) throws Exception {
        var r = raw(method, path, body);
        assertThat(r.statusCode()).as(method + " " + path + ": " + r.body()).isBetween(200, 299);
        return json.readTree(r.body());
    }

    void alert(String code, int count) throws Exception {
        kafka.send(OrderAlertConsumer.ALERTS, code, "{\"event\":\"order.suspicious\",\"data\":{\"code\":\"" + code
                + "\",\"rule\":\"COD_SAME_PHONE\",\"orderCount\":" + count + ",\"windowMinutes\":10}}").get();
    }

    @Test
    void alertIsShownOnceAndOnlyWhileTheOrderIsOpen() throws Exception {
        assertThat(raw("GET", "/api/v1/admin/order-alerts", null).statusCode()).isEqualTo(401);
        String sku = jdbc.sql("SELECT sku FROM product_variants WHERE stock_qty > 20 LIMIT 1").query(String.class).single();
        String code = call("POST", "/api/v1/orders", Map.of("items", List.of(Map.of("sku", sku, "qty", 1)),
                "customerName", "Risk Test", "customerPhone", "0912345678", "paymentMethod", "COD",
                "shippingAddress", Map.of("line1", "1 Test", "province", "Hà Nội"))).get("code").asString();
        token = call("POST", "/api/v1/auth/login", Map.of("email", "admin@test.local", "password", "admin-password-123"))
                .get("accessToken").asString();

        alert("KHONG-CO", 9);
        alert(code, 4);
        alert(code, 3);   // trùng, số cũ hơn
        JsonNode list = null;
        for (int i = 0; i < 100 && (list == null || list.isEmpty()); i++) {
            Thread.sleep(200);
            list = call("GET", "/api/v1/admin/order-alerts", null);
        }
        Thread.sleep(1000);
        list = call("GET", "/api/v1/admin/order-alerts", null);
        assertThat(list).hasSize(1);
        assertThat(list.get(0).get("orderCode").asString()).isEqualTo(code);
        assertThat(list.get(0).get("orderCount").asInt()).isEqualTo(4);
        assertThat(call("GET", "/api/v1/admin/orders/" + code, null).get("status").asString()).isEqualTo("NEW");

        call("PATCH", "/api/v1/admin/orders/" + code + "/status", Map.of("status", "CANCELLED", "note", "test"));
        assertThat(call("GET", "/api/v1/admin/order-alerts", null)).isEmpty();
    }
}
