package vn.shop.perfume.integration;

import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryRegistry;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import vn.shop.perfume.inventory.LowStockDetected;
import vn.shop.perfume.order.OrderEvents.OrderCancelled;
import vn.shop.perfume.order.OrderEvents.OrderPaid;
import vn.shop.perfume.order.OrderEvents.OrderPaymentFailed;
import vn.shop.perfume.order.OrderEvents.OrderPlaced;

/**
 * Đẩy sự kiện đơn hàng và hàng sắp hết sang n8n (ví dụ: nhắn Telegram/Zalo cho shop, ghi Google Sheet).
 * Chỉ bật khi có N8N_WEBHOOK_URL. Chạy qua Event Publication Registry: gửi lỗi (sau retry) thì sự kiện
 * vẫn ở trạng thái chưa hoàn tất và được gửi lại khi khởi động lại, không mất thông báo.
 */
@Component
@ConditionalOnExpression("'${app.n8n.webhook-url:}' != ''")
class N8nOrderWebhook {
    private static final Logger log = LoggerFactory.getLogger(N8nOrderWebhook.class);
    private final RestClient client;
    private final String url;
    private final io.github.resilience4j.circuitbreaker.CircuitBreaker cb;
    private final io.github.resilience4j.retry.Retry retry;

    @Autowired
    N8nOrderWebhook(RestClient.Builder builder, CircuitBreakerRegistry cbs, RetryRegistry retries,
                    @Value("${app.n8n.webhook-url}") String url, @Value("${app.n8n.secret:}") String secret) {
        this(withTimeouts(builder, secret).build(), url, cbs, retries);
    }

    N8nOrderWebhook(RestClient client, String url, CircuitBreakerRegistry cbs, RetryRegistry retries) {
        this.client = client;
        this.url = url;
        this.cb = cbs.circuitBreaker("n8n");
        this.retry = retries.retry("n8n");
    }

    private static RestClient.Builder withTimeouts(RestClient.Builder builder, String secret) {
        // HTTP/1.1: mặc định JDK client gửi Upgrade h2c qua http://, n8n trả 404 cho kiểu yêu cầu đó
        HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(3)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(5));
        RestClient.Builder b = builder.clone().requestFactory(factory);
        if (!secret.isBlank()) b.defaultHeader("X-Webhook-Secret", secret);
        return b;
    }

    @ApplicationModuleListener
    void on(OrderPlaced e) { send("order.placed", e.code(), e); }

    @ApplicationModuleListener
    void on(OrderPaid e) { send("order.paid", e.code(), e); }

    @ApplicationModuleListener
    void on(OrderPaymentFailed e) { send("order.payment_failed", e.code(), e); }

    @ApplicationModuleListener
    void on(OrderCancelled e) { send("order.cancelled", e.code(), e); }

    @ApplicationModuleListener
    void on(LowStockDetected e) { send("inventory.low_stock", e.sku(), e); }

    void send(String event, String code, Object payload) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("event", event);
        body.put("data", payload);
        HttpClientErrorException[] rejected = new HttpClientErrorException[1];
        Runnable call = () -> {
            try {
                client.post().uri(url).body(body).retrieve().toBodilessEntity();
            } catch (HttpClientErrorException ex) {
                // 4xx (vd. 404 khi workflow chưa Publish): n8n vẫn sống, thử lại vô ích và không tính là lỗi mạch
                rejected[0] = ex;
            }
        };
        // Retry bên ngoài circuit breaker: mạch mở thì thử lại cũng không gọi mạng
        retry.executeRunnable(() -> cb.executeRunnable(call));
        if (rejected[0] != null) {
            // Bỏ qua sự kiện, chỉ ghi một dòng WARN thay vì ném lỗi kèm stack trace dài
            log.warn("n8n từ chối {} đơn {}: HTTP {} (workflow đã Publish chưa? {})",
                    event, code, rejected[0].getStatusCode().value(), url);
            return;
        }
        log.debug("Đã gửi {} đơn {} sang n8n", event, code);
    }
}
