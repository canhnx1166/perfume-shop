package vn.shop.perfume.payment;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import vn.shop.perfume.AbstractIntegrationTest;

/** Mặc định provider=none: chỉ COD, checkout trả 503 dạng ProblemDetail. */
class PaymentDisabledIntegrationTest extends AbstractIntegrationTest {
    @Value("${local.server.port}") int port;

    @Test
    void checkoutIs503ProblemWhenNoProvider() throws Exception {
        HttpClient http = HttpClient.newHttpClient();
        var provider = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/payments/provider")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(provider.body()).contains("\"provider\":\"none\"", "\"enabled\":false");

        var r = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/payments/PSX/checkout"))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{\"phone\":\"0912345678\"}")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).isEqualTo(503);
        assertThat(r.headers().firstValue("Content-Type")).hasValueSatisfying(v -> assertThat(v).contains("application/problem+json"));
        assertThat(r.body()).contains("Thanh toán online chưa bật");
    }
}
