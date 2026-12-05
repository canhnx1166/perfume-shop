package vn.shop.perfume.shared;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Giới hạn tần suất theo IP cho các endpoint dễ bị lạm dụng (đăng nhập dò mật khẩu, spam đơn).
 * trustedProxies: chỉ tin X-Forwarded-For khi request đến từ các địa chỉ này (Next.js rewrite chạy cùng máy).
 */
@ConfigurationProperties("app.rate-limit")
public record RateLimitProperties(boolean enabled, String backend, List<String> trustedProxies, List<Rule> rules) {
    /**
     * uri: nhãn uri ghi vào metric http.server.requests khi request bị chặn 429 (filter chạy trước Spring MVC nên
     * không có route). Bỏ trống = dùng path; đặt dạng route của controller (vd /api/v1/payments/{code}/checkout)
     * để cùng chuỗi metric với request không bị chặn.
     */
    public record Rule(String name, String method, String path, int capacity, Duration period, String uri) {
        public String metricUri() { return uri == null || uri.isBlank() ? path : uri; }
    }
}
