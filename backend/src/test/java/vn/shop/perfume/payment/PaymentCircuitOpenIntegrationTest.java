package vn.shop.perfume.payment;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.json.JsonMapper;
import vn.shop.perfume.AbstractIntegrationTest;

/**
 * Adapter PayOS thật trỏ tới cổng không kết nối được (khóa GIẢ): cổng lỗi -> 502; circuit breaker "payment" mở
 * -> 503 + Retry-After (không gọi cổng nữa), để client phân biệt "cổng vừa lỗi" với "đang tạm ngưng gọi".
 */
@TestPropertySource(properties = {"app.payment.payos.endpoint=http://127.0.0.1:9",
        "app.payment.payos.client-id=test-client", "app.payment.payos.api-key=test-key",
        "app.payment.payos.checksum-key=test-checksum", "app.payment.connect-timeout=500ms",
        "app.rate-limit.enabled=false"})
class PaymentCircuitOpenIntegrationTest extends AbstractIntegrationTest {
    @Value("${local.server.port}") int port;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;
    @Autowired CircuitBreakerRegistry circuitBreakers;
    final HttpClient http = HttpClient.newHttpClient();

    @AfterEach
    void closeCircuit() { circuitBreakers.circuitBreaker("payment").reset(); }

    HttpResponse<String> post(String path, String body) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json").header("Idempotency-Key", UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    String placeOrder() throws Exception {
        long productId = jdbc.sql("SELECT id FROM products WHERE slug = 'dior-sauvage-edp'").query(Long.class).single();
        String sku = "CB-" + Long.toString(System.nanoTime(), 36).toUpperCase();
        jdbc.sql("""
                INSERT INTO product_variants(product_id, sku, volume_ml, type, price, cost_price, stock_qty)
                VALUES (:p, :s, 5, 'DECANT', 150000, 80000, 5)
                """).param("p", productId).param("s", sku).update();
        String body = json.writeValueAsString(Map.of("items", List.of(Map.of("sku", sku, "qty", 1)),
                "customerName", "CB Test", "customerPhone", "0912345670", "paymentMethod", "BANK_TRANSFER",
                "shippingAddress", Map.of("line1", "1 Test", "province", "Hà Nội")));
        HttpResponse<String> r = post("/api/v1/orders", body);
        assertThat(r.statusCode()).isEqualTo(201);
        return json.readTree(r.body()).get("code").asString();
    }

    @Test
    void gatewayErrorIs502ButOpenCircuitIs503WithRetryAfter() throws Exception {
        String code = placeOrder();

        HttpResponse<String> down = post("/api/v1/payments/" + code + "/checkout", "{\"phone\":\"0912345670\"}");
        assertThat(down.statusCode()).as("cổng không kết nối được").isEqualTo(502);
        assertThat(down.headers().firstValue("Retry-After")).isEmpty();

        circuitBreakers.circuitBreaker("payment").transitionToOpenState();
        HttpResponse<String> open = post("/api/v1/payments/" + code + "/checkout", "{\"phone\":\"0912345670\"}");
        assertThat(open.statusCode()).as("mạch mở: tạm ngưng gọi cổng").isEqualTo(503);
        assertThat(open.headers().firstValue("Retry-After")).hasValue("30");
        assertThat(open.body()).contains("Cổng thanh toán tạm ngưng");
    }
}
