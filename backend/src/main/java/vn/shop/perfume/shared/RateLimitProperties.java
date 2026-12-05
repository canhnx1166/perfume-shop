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
    public record Rule(String name, String method, String path, int capacity, Duration period) {}
}
