package vn.shop.perfume.payment;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.net.http.HttpClient;
import java.util.function.Supplier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

/**
 * Chỉ tạo adapter của cổng được chọn (app.payment.provider). Thiếu khóa thì báo lỗi ngay lúc khởi động,
 * không để tới khi khách bấm thanh toán mới lộ.
 */
@Configuration
@EnableConfigurationProperties(PaymentProperties.class)
class PaymentConfig {

    @Bean
    ResilientCall paymentCall(CircuitBreakerRegistry registry) {
        return circuitBreakerCall(registry.circuitBreaker("payment"));
    }

    static ResilientCall circuitBreakerCall(CircuitBreaker cb) {
        return new ResilientCall() {
            @Override
            public <T> T call(Supplier<T> call) {
                try {
                    return cb.executeSupplier(call);
                } catch (CallNotPermittedException e) {
                    // mạch mở: sau wait-duration-in-open-state sẽ cho gọi thử lại (HALF_OPEN)
                    long waitMs = cb.getCircuitBreakerConfig().getWaitIntervalFunctionInOpenState().apply(1);
                    int retryAfter = (int) Math.max(1, Math.ceil(waitMs / 1000.0));
                    throw new GatewayUnavailableException(
                            "Cổng thanh toán đang tạm ngưng do lỗi liên tiếp, vui lòng thử lại sau ít phút", retryAfter, e);
                } catch (RestClientException e) {
                    throw new GatewayException("Không kết nối được cổng thanh toán", e);
                }
            }
        };
    }

    @Bean
    @ConditionalOnProperty(name = "app.payment.provider", havingValue = "vnpay")
    VnPayGateway vnPayGateway(PaymentProperties p) {
        require("VNPAY_TMN_CODE", p.vnpay().tmnCode());
        require("VNPAY_HASH_SECRET", p.vnpay().hashSecret());
        return new VnPayGateway(p.vnpay());
    }

    @Bean
    @ConditionalOnProperty(name = "app.payment.provider", havingValue = "momo")
    MomoGateway momoGateway(PaymentProperties p, RestClient.Builder builder, ResilientCall call) {
        require("MOMO_PARTNER_CODE", p.momo().partnerCode());
        require("MOMO_ACCESS_KEY", p.momo().accessKey());
        require("MOMO_SECRET_KEY", p.momo().secretKey());
        RestClient client = client(builder, p).baseUrl(p.momo().endpoint()).build();
        return new MomoGateway(p.momo(), proxy(client, MomoGateway.MomoApi.class), call);
    }

    @Bean
    @ConditionalOnProperty(name = "app.payment.provider", havingValue = "payos")
    PayOsGateway payOsGateway(PaymentProperties p, RestClient.Builder builder, ResilientCall call) {
        require("PAYOS_CLIENT_ID", p.payos().clientId());
        require("PAYOS_API_KEY", p.payos().apiKey());
        require("PAYOS_CHECKSUM_KEY", p.payos().checksumKey());
        RestClient client = client(builder, p).baseUrl(p.payos().endpoint())
                .defaultHeader("x-client-id", p.payos().clientId())
                .defaultHeader("x-api-key", p.payos().apiKey())
                .build();
        return new PayOsGateway(p.payos(), proxy(client, PayOsGateway.PayOsApi.class), call);
    }

    /** RestClient có timeout: cổng thanh toán treo không được giữ luồng của khách mãi. */
    static RestClient.Builder client(RestClient.Builder builder, PaymentProperties p) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(p.connectTimeout()).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(p.readTimeout());
        return builder.clone().requestFactory(factory);
    }

    static <T> T proxy(RestClient client, Class<T> api) {
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(client)).build().createClient(api);
    }

    private static void require(String env, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Đã chọn cổng thanh toán nhưng thiếu biến môi trường " + env);
        }
    }
}
