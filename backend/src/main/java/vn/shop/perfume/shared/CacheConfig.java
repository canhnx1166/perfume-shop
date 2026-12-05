package vn.shop.perfume.shared;

import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.Map;
import org.springframework.boot.cache.autoconfigure.CacheManagerCustomizer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * Spring Cache. Mặc định Caffeine (trong bộ nhớ, mỗi instance một bản). Muốn dùng chung giữa nhiều instance:
 * đặt spring.cache.type=redis (GĐ2, cần Redis) — các @Cacheable/@CacheEvict giữ nguyên, DTO đã Serializable.
 * Advice cache bọc NGOÀI advice transaction (order cao hơn): @CacheEvict chạy sau khi transaction ghi DB đã commit,
 * tránh request khác kịp nạp lại dữ liệu cũ vào cache.
 */
@Configuration
@EnableCaching(order = Ordered.LOWEST_PRECEDENCE - 10)
class CacheConfig {
    /** Thời gian sống theo mức độ thay đổi của dữ liệu; tồn kho/giá trên trang chi tiết chấp nhận trễ tối đa 30s. */
    static final Map<String, Duration> TTL = Map.of(
            CacheNames.BRANDS, Duration.ofHours(1),
            CacheNames.CATEGORIES, Duration.ofHours(1),
            CacheNames.NOTES, Duration.ofHours(1),
            CacheNames.PRODUCT_DETAIL, Duration.ofSeconds(30),
            CacheNames.DASHBOARD, Duration.ofMinutes(2),
            CacheNames.REPORTS, Duration.ofMinutes(2));

    @Bean
    CacheManagerCustomizer<CaffeineCacheManager> caffeineTtl() {
        return manager -> {
            TTL.forEach((name, ttl) -> manager.registerCustomCache(name, Caffeine.newBuilder()
                    .expireAfterWrite(ttl).maximumSize(name.equals(CacheNames.PRODUCT_DETAIL) ? 2000 : 500)
                    .recordStats() // số liệu hit/miss lên /actuator/prometheus
                    .build()));
        };
    }
}
