package vn.shop.perfume.shared;

import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.Map;
import org.springframework.boot.cache.autoconfigure.CacheManagerCustomizer;
import org.springframework.boot.cache.autoconfigure.RedisCacheManagerBuilderCustomizer;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.interceptor.LoggingCacheErrorHandler;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * Spring Cache. CACHE_TYPE=caffeine (mặc định, trong bộ nhớ, mỗi instance một bản) hoặc redis (dùng chung giữa
 * các instance, cần Redis trong docker-compose.infra.yml). @Cacheable/@CacheEvict giữ nguyên, DTO đã Serializable.
 * Advice cache bọc NGOÀI advice transaction (order cao hơn): @CacheEvict chạy sau khi transaction ghi DB đã commit,
 * tránh request khác kịp nạp lại dữ liệu cũ vào cache.
 */
@Configuration
@EnableCaching(order = Ordered.LOWEST_PRECEDENCE - 10)
class CacheConfig implements CachingConfigurer {
    /** Thời gian sống theo mức độ thay đổi của dữ liệu; tồn kho/giá trên trang chi tiết chấp nhận trễ tối đa 30s. */
    static final Map<String, Duration> TTL = Map.of(
            CacheNames.BRANDS, Duration.ofHours(1),
            CacheNames.CATEGORIES, Duration.ofHours(1),
            CacheNames.NOTES, Duration.ofHours(1),
            CacheNames.PRODUCT_DETAIL, Duration.ofSeconds(30),
            CacheNames.DASHBOARD, Duration.ofMinutes(2),
            CacheNames.REPORTS, Duration.ofMinutes(2));

    /**
     * Cache lỗi (vd. Redis tắt) KHÔNG làm hỏng request: ghi log rồi coi như cache miss, đọc thẳng DB.
     * Kết hợp timeout Redis ngắn (spring.data.redis.timeout) để không treo lâu.
     */
    @Override
    public CacheErrorHandler errorHandler() {
        return new LoggingCacheErrorHandler(false);
    }

    /** Redis (spring.cache.type=redis): cùng TTL như Caffeine, khóa có tiền tố perfume:cache:. */
    @Bean
    RedisCacheManagerBuilderCustomizer redisTtl() {
        return builder -> {
            builder.cacheDefaults(RedisCacheConfiguration.defaultCacheConfig()
                    .prefixCacheNameWith("perfume:cache:").entryTtl(Duration.ofMinutes(5)).disableCachingNullValues());
            TTL.forEach((name, ttl) -> builder.withCacheConfiguration(name, RedisCacheConfiguration.defaultCacheConfig()
                    .prefixCacheNameWith("perfume:cache:").entryTtl(ttl).disableCachingNullValues()));
            builder.enableStatistics();
        };
    }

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
