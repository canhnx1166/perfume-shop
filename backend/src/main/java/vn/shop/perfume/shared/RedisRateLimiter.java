package vn.shop.perfume.shared;

import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.ConsumptionProbe;
import io.github.bucket4j.distributed.ExpirationAfterWriteStrategy;
import io.github.bucket4j.redis.lettuce.Bucket4jLettuce;
import io.github.bucket4j.redis.lettuce.cas.LettuceBasedProxyManager;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.codec.ByteArrayCodec;
import io.lettuce.core.codec.RedisCodec;
import io.lettuce.core.codec.StringCodec;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Bucket lưu trong Redis: nhiều instance backend dùng chung giới hạn. Redis lỗi/tắt thì tạm dùng bucket trong bộ nhớ
 * (vẫn chặn spam ở mức từng instance) và thử kết nối lại sau 30 giây — không để Redis kéo sập đăng nhập/đặt hàng.
 */
class RedisRateLimiter implements RateLimiter, AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(RedisRateLimiter.class);
    private final RedisClient client;
    private final InMemoryRateLimiter fallback = new InMemoryRateLimiter();
    private volatile LettuceBasedProxyManager<String> proxy;
    private volatile StatefulRedisConnection<String, byte[]> connection;
    private volatile long retryAt;

    RedisRateLimiter(String host, int port, String password, Duration timeout) {
        RedisURI.Builder b = RedisURI.builder().withHost(host).withPort(port).withTimeout(timeout);
        if (password != null && !password.isBlank()) b.withPassword(password.toCharArray());
        this.client = RedisClient.create(b.build());
        // Redis tắt: kết nối thất bại nhanh, không giữ request đăng nhập/đặt hàng chờ 10 giây mặc định
        client.setOptions(io.lettuce.core.ClientOptions.builder()
                .socketOptions(io.lettuce.core.SocketOptions.builder().connectTimeout(timeout).build())
                .autoReconnect(false).build());
    }

    @Override
    public Result tryConsume(String key, BucketConfiguration config) {
        LettuceBasedProxyManager<String> p = proxy();
        if (p != null) {
            try {
                ConsumptionProbe probe = p.getProxy(key, () -> config).tryConsumeAndReturnRemaining(1);
                return new Result(probe.isConsumed(), probe.getRemainingTokens(),
                        probe.isConsumed() ? 0 : Math.max(1, TimeUnit.NANOSECONDS.toSeconds(probe.getNanosToWaitForRefill()) + 1));
            } catch (RuntimeException e) {
                log.warn("Rate limit Redis lỗi, tạm dùng bộ nhớ: {}", e.getMessage());
                reset();
            }
        }
        return fallback.tryConsume(key, config);
    }

    private LettuceBasedProxyManager<String> proxy() {
        if (proxy != null) return proxy;
        if (System.currentTimeMillis() < retryAt) return null;
        synchronized (this) {
            if (proxy != null) return proxy;
            try {
                connection = client.connect(RedisCodec.of(StringCodec.UTF8, ByteArrayCodec.INSTANCE));
                proxy = Bucket4jLettuce.casBasedBuilder(connection)
                        // bucket hết hạn khi đã đầy lại + 1 phút, Redis không giữ khóa của IP cũ mãi
                        .expirationAfterWrite(ExpirationAfterWriteStrategy.basedOnTimeForRefillingBucketUpToMax(Duration.ofMinutes(1)))
                        .build();
                log.info("Rate limit dùng Redis");
            } catch (RuntimeException e) {
                log.warn("Không kết nối được Redis cho rate limit, dùng bộ nhớ: {}", e.getMessage());
                reset();
            }
            return proxy;
        }
    }

    private synchronized void reset() {
        proxy = null;
        retryAt = System.currentTimeMillis() + 30_000;
        if (connection != null) {
            try { connection.close(); } catch (RuntimeException ignored) { }
            connection = null;
        }
    }

    @Override
    public void close() {
        reset();
        client.shutdown();
    }
}
