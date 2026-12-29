package vn.shop.perfume.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import vn.shop.perfume.AbstractIntegrationTest;

/** Không có khóa cổng nào: chỉ COD; đặt đơn trả trước bị từ chối 422; IPN của cổng chưa bật trả 404. */
class PaymentDisabledIntegrationTest extends AbstractIntegrationTest {
    @Value("${local.server.port}") int port;

    @Test
    void onlyCodWhenNoGatewayKeys() throws Exception {
        HttpClient http = HttpClient.newHttpClient();
        var methods = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/payments/methods")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(methods.body()).contains("\"COD\"").doesNotContain("MOMO", "ZALOPAY", "BANK_TRANSFER", "CARD");

        String order = """
                {"items":[{"sku":"DIOR-SAUVAGE-EDP-10","qty":1}],"customerName":"A","customerPhone":"0912345678",
                 "paymentMethod":"MOMO","shippingAddress":{"line1":"1","province":"HN"}}""";
        var placed = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/orders"))
                .header("Content-Type", "application/json").header("Idempotency-Key", UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofString(order)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(placed.statusCode()).isEqualTo(422);
        assertThat(placed.headers().firstValue("Content-Type")).hasValueSatisfying(v -> assertThat(v).contains("application/problem+json"));
        assertThat(placed.body()).contains("chưa bật");

        var ipn = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/payments/momo/ipn"))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{}")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(ipn.statusCode()).isEqualTo(404);
    }
}
