package vn.shop.perfume.payment;

/**
 * Không gọi cổng vì circuit breaker đang MỞ (cổng lỗi liên tiếp): tạm ngưng chứ không phải cổng vừa trả lỗi,
 * nên controller trả 503 + Retry-After (lỗi thật từ cổng vẫn là 502).
 */
class GatewayUnavailableException extends GatewayException {
    private final int retryAfterSeconds;

    GatewayUnavailableException(String message, int retryAfterSeconds, Throwable cause) {
        super(message, cause);
        this.retryAfterSeconds = retryAfterSeconds;
    }

    int retryAfterSeconds() { return retryAfterSeconds; }
}
