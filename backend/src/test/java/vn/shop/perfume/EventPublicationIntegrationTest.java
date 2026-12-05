package vn.shop.perfume;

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
import tools.jackson.databind.json.JsonMapper;

/** Đặt đơn -> sự kiện OrderPlaced được ghi vào event_publication (outbox) và listener đánh dấu hoàn tất. */
class EventPublicationIntegrationTest extends AbstractIntegrationTest {
    @Value("${local.server.port}") int port;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;

    /** Biến thể mới có tồn kho, gắn vào sản phẩm đang bán. */
    String newSku() {
        long productId = jdbc.sql("SELECT id FROM products WHERE slug = 'dior-sauvage-edp'").query(Long.class).single();
        String sku = "EV-" + Long.toString(System.nanoTime(), 36).toUpperCase();
        jdbc.sql("""
                INSERT INTO product_variants(product_id, sku, volume_ml, type, price, cost_price, stock_qty)
                VALUES (:p, :s, 5, 'DECANT', 150000, 80000, 5)
                """).param("p", productId).param("s", sku).update();
        return sku;
    }

    @Test
    void orderPlacedIsStoredAndCompleted() throws Exception {
        String sku = newSku();
        String body = json.writeValueAsString(Map.of("items", List.of(Map.of("sku", sku, "qty", 1)),
                "customerName", "Event Test", "customerPhone", "0912345678", "paymentMethod", "COD",
                "shippingAddress", Map.of("line1", "1 Test", "province", "Hà Nội")));
        HttpResponse<String> r = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/orders"))
                .header("Content-Type", "application/json").header("Idempotency-Key", UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).isEqualTo(201);
        String code = json.readTree(r.body()).get("code").asString();

        // listener chạy bất đồng bộ sau commit -> chờ tối đa 10 giây
        long completed = 0;
        for (int i = 0; i < 50 && completed == 0; i++) {
            completed = jdbc.sql("""
                    SELECT count(*) FROM event_publication
                    WHERE event_type LIKE '%OrderPlaced' AND serialized_event LIKE :c AND completion_date IS NOT NULL
                    """).param("c", "%" + code + "%").query(Long.class).single();
            if (completed == 0) Thread.sleep(200);
        }
        assertThat(completed).as("OrderPlaced của đơn %s đã được listener xử lý", code).isGreaterThanOrEqualTo(1);
    }
}
