package vn.shop.perfume.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.json.JsonMapper;
import vn.shop.perfume.AbstractIntegrationTest;

/** Luồng VNPay sandbox đầu-cuối với khóa GIẢ: tạo URL -> VNPay gửi về (ký lại) -> đơn PAID, IPN lần 2 báo đã xác nhận. */
@TestPropertySource(properties = {"app.payment.vnpay.tmn-code=TESTTMN",
        "app.payment.vnpay.hash-secret=fake-test-secret"})
class VnPayFlowIntegrationTest extends AbstractIntegrationTest {
    @Value("${local.server.port}") int port;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;
    final HttpClient http = HttpClient.newHttpClient();

    HttpResponse<String> send(String method, String path, String body) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).header("Content-Type", "application/json")
                .header("Idempotency-Key", UUID.randomUUID().toString());
        b = body == null ? b.method(method, HttpRequest.BodyPublishers.noBody()) : b.method(method, HttpRequest.BodyPublishers.ofString(body));
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    String placeOrder() throws Exception {
        long productId = jdbc.sql("SELECT id FROM products WHERE slug = 'dior-sauvage-edp'").query(Long.class).single();
        String sku = "PAY-" + Long.toString(System.nanoTime(), 36).toUpperCase();
        jdbc.sql("""
                INSERT INTO product_variants(product_id, sku, volume_ml, type, price, cost_price, stock_qty)
                VALUES (:p, :s, 5, 'DECANT', 150000, 80000, 5)
                """).param("p", productId).param("s", sku).update();
        String body = json.writeValueAsString(Map.of("items", List.of(Map.of("sku", sku, "qty", 1)),
                "customerName", "Pay Test", "customerPhone", "0912345678", "paymentMethod", "CARD",
                "shippingAddress", Map.of("line1", "1 Test", "province", "Hà Nội")));
        HttpResponse<String> r = send("POST", "/api/v1/orders", body);
        assertThat(r.statusCode()).isEqualTo(201);
        return json.readTree(r.body()).get("code").asString();
    }

    @Test
    void checkoutThenSignedReturnMarksOrderPaid() throws Exception {
        assertThat(send("GET", "/api/v1/payments/methods", null).body()).contains("\"CARD\"", "\"vnpay\"");
        String code = placeOrder();

        assertThat(send("POST", "/api/v1/payments/" + code + "/checkout", "{\"phone\":\"0999999999\"}").statusCode())
                .as("sai SĐT thì không lộ đơn").isEqualTo(404);
        HttpResponse<String> co = send("POST", "/api/v1/payments/" + code + "/checkout", "{\"phone\":\"0912345678\"}");
        assertThat(co.statusCode()).isEqualTo(200);
        String url = json.readTree(co.body()).get("checkoutUrl").asString();
        assertThat(url).startsWith("https://sandbox.vnpayment.vn/").contains("vnp_BankCode=INTCARD");

        Map<String, String> back = new TreeMap<>(GatewaySignatureTest.query(url));
        back.remove("vnp_SecureHash");
        back.put("vnp_ResponseCode", "00");
        back.put("vnp_TransactionStatus", "00");
        back.put("vnp_TransactionNo", "14000002");
        back.put("vnp_SecureHash", Signatures.hmacSha512("fake-test-secret", VnPayGateway.canonical(back)));
        String qs = back.entrySet().stream().map(e -> e.getKey() + "=" + java.net.URLEncoder.encode(e.getValue(), java.nio.charset.StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));

        HttpResponse<String> ret = send("GET", "/api/v1/payments/vnpay/return?" + qs, null);
        assertThat(ret.statusCode()).isEqualTo(200);
        assertThat(ret.body()).contains("\"success\":true");
        assertThat(jdbc.sql("SELECT payment_status FROM orders WHERE code = :c").param("c", code).query(String.class).single()).isEqualTo("PAID");
        assertThat(jdbc.sql("SELECT status FROM orders WHERE code = :c").param("c", code).query(String.class).single()).isEqualTo("CONFIRMED");

        assertThat(send("GET", "/api/v1/payments/vnpay/ipn?" + qs, null).body()).contains("\"RspCode\":\"02\"");
        assertThat(send("GET", "/api/v1/payments/vnpay/ipn?" + qs.replace("vnp_Amount=", "vnp_Amount=1"), null).body())
                .contains("\"RspCode\":\"97\"");
    }
}
