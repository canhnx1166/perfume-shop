package vn.shop.perfume;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.context.TestPropertySource;

/** Bucket4j: quá 3 lần đăng nhập/phút từ một IP thì 429 ProblemDetail + Retry-After; IP khác (qua proxy tin cậy) không bị ảnh hưởng. */
@TestPropertySource(properties = {
        "app.rate-limit.enabled=true",
        "app.rate-limit.rules[0].name=login", "app.rate-limit.rules[0].method=POST",
        "app.rate-limit.rules[0].path=/api/v1/auth/login", "app.rate-limit.rules[0].capacity=3",
        "app.rate-limit.rules[0].period=1m"})
class RateLimitIntegrationTest extends AbstractIntegrationTest {
    @Value("${local.server.port}") int port;
    final HttpClient http = HttpClient.newHttpClient();

    HttpResponse<String> login(String forwardedFor) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/auth/login"))
                .header("Content-Type", "application/json").header("X-Forwarded-For", forwardedFor)
                .POST(HttpRequest.BodyPublishers.ofString("{\"email\":\"nobody@test.local\",\"password\":\"wrong-password\"}"));
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void fourthLoginInAMinuteIs429() throws Exception {
        String ip = "203.0.113." + (System.nanoTime() % 200 + 1);
        for (int i = 0; i < 3; i++) assertThat(login(ip).statusCode()).isNotEqualTo(429);
        HttpResponse<String> blocked = login(ip);
        assertThat(blocked.statusCode()).isEqualTo(429);
        assertThat(blocked.headers().firstValue("Content-Type").orElse("")).contains("application/problem+json");
        assertThat(blocked.headers().firstValue("Retry-After")).isPresent();
        assertThat(blocked.body()).contains("\"status\":429", "Quá nhiều yêu cầu");

        assertThat(login("198.51.100.7").statusCode()).as("IP khác vẫn được").isNotEqualTo(429);

        // metric của request bị chặn mang đúng route (Grafana biết API nào bị rate limit), không phải uri="UNKNOWN"
        String metrics = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/actuator/prometheus")).build(),
                HttpResponse.BodyHandlers.ofString()).body();
        assertThat(metrics.lines().filter(l -> l.startsWith("http_server_requests_seconds_count") && l.contains("status=\"429\"")))
                .isNotEmpty()
                .allMatch(l -> l.contains("uri=\"/api/v1/auth/login\""));
    }
}
