package vn.shop.perfume.payment;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.net.http.HttpClient;
import java.util.function.Supplier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tạo adapter cho từng cổng có đủ khóa; nhiều cổng chạy song song (MoMo + ZaloPay + VNPay + PayOS).
 * Khóa rỗng = cổng tắt, phương thức tương ứng không hiện cho khách (xem PaymentRouter).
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

    // Mỗi cổng bật khi đủ khóa (biến môi trường khác rỗng). Thiếu khóa thì phương thức tương ứng không hiện ở trang thanh toán.

    @Bean
    @ConditionalOnExpression("'${app.payment.vnpay.tmn-code:}' != '' and '${app.payment.vnpay.hash-secret:}' != ''")
    VnPayGateway vnPayGateway(PaymentProperties p) {
        return new VnPayGateway(p.vnpay());
    }

    @Bean
    @ConditionalOnExpression("'${app.payment.momo.partner-code:}' != '' and '${app.payment.momo.access-key:}' != '' and '${app.payment.momo.secret-key:}' != ''")
    MomoGateway momoGateway(PaymentProperties p, RestClient.Builder builder, ResilientCall call) {
        RestClient client = client(builder, p).baseUrl(p.momo().endpoint()).build();
        return new MomoGateway(p.momo(), p.ipnUrl("/api/v1/payments/momo/ipn"), proxy(client, MomoGateway.MomoApi.class), call);
    }

    @Bean
    @ConditionalOnExpression("'${app.payment.zalopay.app-id:}' != '' and '${app.payment.zalopay.key1:}' != '' and '${app.payment.zalopay.key2:}' != ''")
    ZaloPayGateway zaloPayGateway(PaymentProperties p, RestClient.Builder builder, ResilientCall call, JsonMapper json) {
        RestClient client = client(builder, p).baseUrl(p.zalopay().endpoint()).build();
        return new ZaloPayGateway(p.zalopay(), p.ipnUrl("/api/v1/payments/zalopay/callback"),
                proxy(client, ZaloPayGateway.ZaloPayApi.class), call, json);
    }

    @Bean
    @ConditionalOnExpression("'${app.payment.payos.client-id:}' != '' and '${app.payment.payos.api-key:}' != '' and '${app.payment.payos.checksum-key:}' != ''")
    PayOsGateway payOsGateway(PaymentProperties p, RestClient.Builder builder, ResilientCall call) {
        RestClient client = client(builder, p).baseUrl(p.payos().endpoint())
                .defaultHeader("x-client-id", p.payos().clientId())
                .defaultHeader("x-api-key", p.payos().apiKey())
                .build();
        return new PayOsGateway(p.payos(), proxy(client, PayOsGateway.PayOsApi.class), call);
    }

    /** RestClient có timeout: cổng thanh toán treo không được giữ luồng của khách mãi. */
    static RestClient.Builder client(RestClient.Builder builder, PaymentProperties p) {
        // HTTP/1.1: client JDK mặc định thử nâng cấp h2c trên http:// (cổng giả, proxy nội bộ) và một số server từ chối
        HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(p.connectTimeout()).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(p.readTimeout());
        return builder.clone().requestFactory(factory);
    }

    static <T> T proxy(RestClient client, Class<T> api) {
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(client)).build().createClient(api);
    }
}
