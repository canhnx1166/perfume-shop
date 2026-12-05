package vn.shop.perfume.shared;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(RateLimitProperties.class)
@ConditionalOnProperty(name = "app.rate-limit.enabled", havingValue = "true", matchIfMissing = true)
class RateLimitConfig {

    /** RATE_LIMIT_BACKEND=redis: dùng chung giữa các instance (tự quay về bộ nhớ khi Redis tắt). */
    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(name = "app.rate-limit.backend", havingValue = "redis")
    RedisRateLimiter redisRateLimiter(@Value("${spring.data.redis.host:localhost}") String host,
                                      @Value("${spring.data.redis.port:6379}") int port,
                                      @Value("${spring.data.redis.password:}") String password,
                                      @Value("${spring.data.redis.timeout:500ms}") Duration timeout) {
        return new RedisRateLimiter(host, port, password, timeout);
    }

    /** Mặc định: bucket trong bộ nhớ của từng instance. */
    @Bean
    @ConditionalOnMissingBean(RateLimiter.class)
    RateLimiter inMemoryRateLimiter() { return new InMemoryRateLimiter(); }

    @Bean
    FilterRegistrationBean<RateLimitFilter> rateLimitFilter(RateLimitProperties props, RateLimiter limiter) {
        var reg = new FilterRegistrationBean<>(new RateLimitFilter(props, limiter));
        reg.addUrlPatterns("/api/*");
        reg.setOrder(-200); // trước Spring Security (-100)
        return reg;
    }
}
