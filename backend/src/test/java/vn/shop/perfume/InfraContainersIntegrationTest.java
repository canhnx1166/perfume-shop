package vn.shop.perfume;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.bucket4j.BucketConfiguration;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import vn.shop.perfume.catalog.StorageService;
import vn.shop.perfume.shared.RateLimiter;

/**
 * Chạy với Redis + MinIO thật (Testcontainers): cache Redis, rate limit Bucket4j trên Redis, ảnh lên MinIO.
 * Bỏ qua nếu máy không có Docker.
 */
@Testcontainers(disabledWithoutDocker = true)
class InfraContainersIntegrationTest extends AbstractIntegrationTest {
    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    @Container
    static final GenericContainer<?> MINIO = new GenericContainer<>("cgr.dev/chainguard/minio:latest")
            .withCommand("server", "/data")
            .withEnv("MINIO_ROOT_USER", "test-user")
            .withEnv("MINIO_ROOT_PASSWORD", "test-password-123")
            .withExposedPorts(9000)
            .waitingFor(Wait.forHttp("/minio/health/ready").forPort(9000).withStartupTimeout(Duration.ofSeconds(60)));

    @DynamicPropertySource
    static void infra(DynamicPropertyRegistry r) {
        r.add("spring.data.redis.host", REDIS::getHost);
        r.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        r.add("spring.data.redis.timeout", () -> "2s");
        r.add("spring.cache.type", () -> "redis");
        r.add("app.rate-limit.enabled", () -> "true");
        r.add("app.rate-limit.backend", () -> "redis");
        r.add("app.storage.type", () -> "s3");
        r.add("app.storage.s3.endpoint", () -> "http://" + MINIO.getHost() + ":" + MINIO.getMappedPort(9000));
        r.add("app.storage.s3.access-key", () -> "test-user");
        r.add("app.storage.s3.secret-key", () -> "test-password-123");
    }

    @Value("${local.server.port}") int port;
    @Value("${app.storage.s3.endpoint}") String minioUrl;
    @Autowired CacheManager caches;
    @Autowired StringRedisTemplate redis;
    @Autowired RateLimiter rateLimiter;
    @Autowired StorageService storage;
    final HttpClient http = HttpClient.newHttpClient();

    @Test
    void cacheIsStoredInRedis() throws Exception {
        assertThat(caches).isInstanceOf(RedisCacheManager.class);
        caches.getCache("brands").clear();
        var res = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/brands")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(redis.hasKey("perfume:cache:brands::all")).isTrue();
        assertThat(redis.getExpire("perfume:cache:brands::all")).isPositive();
    }

    @Test
    void rateLimitBucketsAreSharedInRedis() {
        assertThat(rateLimiter.getClass().getSimpleName()).isEqualTo("RedisRateLimiter");
        var cfg = BucketConfiguration.builder()
                .addLimit(l -> l.capacity(2).refillGreedy(2, Duration.ofMinutes(1))).build();
        String key = "it:" + System.nanoTime();
        assertThat(rateLimiter.tryConsume(key, cfg).allowed()).isTrue();
        assertThat(rateLimiter.tryConsume(key, cfg).allowed()).isTrue();
        var third = rateLimiter.tryConsume(key, cfg);
        assertThat(third.allowed()).isFalse();
        assertThat(third.retryAfterSeconds()).isPositive();
        assertThat(redis.hasKey(key)).as("bucket nằm trong Redis").isTrue();
    }

    @Test
    void imagesGoToMinioAndArePublic() throws Exception {
        assertThat(storage.name()).isEqualTo("s3:perfume-images");
        String url = storage.put("products/it-160.png", new byte[] {7, 7, 7}, "image/png");
        assertThat(url).isEqualTo("/media/products/it-160.png");
        // đọc ẩn danh (bucket policy chỉ GetObject) — như trình duyệt qua rewrite /media của Next.js
        var res = http.send(HttpRequest.newBuilder(URI.create(minioUrl + "/perfume-images/products/it-160.png")).build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(res.body()).containsExactly(7, 7, 7);
        assertThat(storage.delete("products/it-160.png")).isTrue();
    }
}
