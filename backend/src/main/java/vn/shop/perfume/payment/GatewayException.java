package vn.shop.perfume.payment;

/** Cổng thanh toán trả lỗi nghiệp vụ hoặc không gọi được (sau khi đã qua circuit breaker). */
class GatewayException extends RuntimeException {
    GatewayException(String message) { super(message); }
    GatewayException(String message, Throwable cause) { super(message, cause); }
}
