package vn.shop.perfume.shared;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.bucket4j.BucketConfiguration;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/** Redis tắt: rate limit vẫn chạy bằng bucket trong bộ nhớ và không làm request chờ lâu. */
class RedisRateLimiterFallbackTest {
    @Test
    void fallsBackToMemoryWhenRedisDown() {
        var cfg = BucketConfiguration.builder()
                .addLimit(l -> l.capacity(2).refillGreedy(2, Duration.ofMinutes(1))).build();
        try (var limiter = new RedisRateLimiter("127.0.0.1", 1, "", Duration.ofMillis(300))) {
            long start = System.nanoTime();
            assertThat(limiter.tryConsume("ip:test", cfg).allowed()).isTrue();
            assertThat(limiter.tryConsume("ip:test", cfg).allowed()).isTrue();
            assertThat(limiter.tryConsume("ip:test", cfg).allowed()).as("vẫn chặn khi hết lượt").isFalse();
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
        }
    }
}
