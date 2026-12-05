package vn.shop.perfume.payment;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình cổng thanh toán, đọc từ biến môi trường (KHÔNG ghi khóa thật vào mã nguồn / application.yml).
 * provider = none | vnpay | momo | payos. Mặc định none: chỉ COD, endpoint checkout trả 503.
 */
@ConfigurationProperties("app.payment")
record PaymentProperties(String provider, String returnUrl, Duration connectTimeout, Duration readTimeout,
                         VnPay vnpay, Momo momo, PayOs payos) {
    record VnPay(String tmnCode, String hashSecret, String payUrl) {}
    record Momo(String partnerCode, String accessKey, String secretKey, String endpoint, String ipnUrl) {}
    record PayOs(String clientId, String apiKey, String checksumKey, String endpoint) {}
}
