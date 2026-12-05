package vn.shop.perfume;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;

/** /actuator/prometheus xuất số liệu HTTP (histogram cho p95), cache Caffeine, circuit breaker, JVM. */
class MetricsIntegrationTest extends AbstractIntegrationTest {
    @Value("${local.server.port}") int port;

    @Test
    void prometheusScrapeHasKeyMetrics() throws Exception {
        HttpClient http = HttpClient.newHttpClient();
        http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/brands")).build(), HttpResponse.BodyHandlers.discarding());
        var r = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/actuator/prometheus")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.body()).contains("http_server_requests_seconds_bucket", "application=\"perfume-api\"",
                "cache_gets_total", "cache=\"brands\"", "resilience4j_circuitbreaker_state", "jvm_memory_used_bytes",
                "hikaricp_connections");
    }
}
