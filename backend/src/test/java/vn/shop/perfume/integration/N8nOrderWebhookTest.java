package vn.shop.perfume.integration;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import vn.shop.perfume.inventory.LowStockDetected;
import vn.shop.perfume.order.OrderEvents.Line;
import vn.shop.perfume.order.OrderEvents.OrderPlaced;

/** n8n webhook: gửi đúng JSON; lỗi 5xx thì thử lại rồi ném lỗi (để Event Publication Registry gửi lại sau). */
class N8nOrderWebhookTest {
    static final String URL = "http://n8n.local/webhook/orders";
    final OrderPlaced event = new OrderPlaced("PS1", "An", "0912345678", 450000, null, vn.shop.perfume.order.PaymentMethod.COD, List.of(new Line("SKU1", "Nước hoa", 1, 450000)), null);

    RetryRegistry retries() {
        return RetryRegistry.of(RetryConfig.custom().maxAttempts(3).waitDuration(Duration.ofMillis(1)).build());
    }

    @Test
    void postsEventJson() {
        RestClient.Builder b = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(b).build();
        server.expect(requestTo(URL)).andExpect(method(HttpMethod.POST))
                .andExpect(content().json("{\"event\":\"order.placed\",\"data\":{\"code\":\"PS1\",\"total\":450000}}"))
                .andRespond(withSuccess());
        new N8nOrderWebhook(new N8nClient(b.build(), URL, CircuitBreakerRegistry.ofDefaults(), retries())).on(event);
        server.verify();
    }

    @Test
    void retriesThenFails() {
        RestClient.Builder b = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(b).build();
        server.expect(ExpectedCount.times(3), requestTo(URL)).andRespond(withServerError());
        var hook = new N8nOrderWebhook(new N8nClient(b.build(), URL, CircuitBreakerRegistry.ofDefaults(), retries()));
        assertThatThrownBy(() -> hook.on(event)).isInstanceOf(Exception.class);
        server.verify();
    }

    @Test
    void clientErrorIsLoggedOnceWithoutRetryOrThrow() {
        RestClient.Builder b = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(b).build();
        server.expect(ExpectedCount.once(), requestTo(URL))
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators
                        .withStatus(org.springframework.http.HttpStatus.NOT_FOUND));
        new N8nOrderWebhook(new N8nClient(b.build(), URL, CircuitBreakerRegistry.ofDefaults(), retries())).on(event);
        server.verify();
    }

    @Test
    void postsLowStockEvent() {
        RestClient.Builder b = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(b).build();
        server.expect(requestTo(URL))
                .andExpect(content().json("{\"event\":\"inventory.low_stock\",\"data\":{\"sku\":\"SKU1\",\"stockQty\":2,\"threshold\":5}}"))
                .andRespond(withSuccess());
        new N8nOrderWebhook(new N8nClient(b.build(), URL, CircuitBreakerRegistry.ofDefaults(), retries())).on(new LowStockDetected(7, "SKU1", 2, 5));
        server.verify();
    }
}
