package vn.shop.perfume.shared;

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

    /** Mặc định trong bộ nhớ; GĐ2 thay bằng bean Redis khi app.rate-limit.backend=redis. */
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
