package vn.shop.perfume.shared;

import io.github.bucket4j.BucketConfiguration;

/** Kho bucket: trong bộ nhớ (mỗi instance riêng) hoặc Redis (dùng chung giữa nhiều instance, GĐ2). */
public interface RateLimiter {
    record Result(boolean allowed, long remaining, long retryAfterSeconds) {}

    Result tryConsume(String key, BucketConfiguration config);
}
