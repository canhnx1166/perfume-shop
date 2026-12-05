package vn.shop.perfume.shared;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.ConsumptionProbe;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

/** Bucket trong bộ nhớ, tự bỏ sau 1 giờ không dùng để không phình RAM khi nhiều IP. */
class InMemoryRateLimiter implements RateLimiter {
    private final Cache<String, Bucket> buckets = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofHours(1)).maximumSize(100_000).build();

    @Override
    public Result tryConsume(String key, BucketConfiguration config) {
        Bucket bucket = buckets.get(key, k -> Bucket.builder().addLimit(config.getBandwidths()[0]).build());
        ConsumptionProbe p = bucket.tryConsumeAndReturnRemaining(1);
        return new Result(p.isConsumed(), p.getRemainingTokens(),
                p.isConsumed() ? 0 : Math.max(1, TimeUnit.NANOSECONDS.toSeconds(p.getNanosToWaitForRefill()) + 1));
    }
}
