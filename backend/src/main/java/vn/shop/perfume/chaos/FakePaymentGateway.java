package vn.shop.perfume.chaos;

import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeoutException;

/**
 * Cổng thanh toán giả: không gọi mạng, trả lỗi hoặc treo theo tỉ lệ cấu hình. Dùng để thấy circuit breaker
 * "payment" chuyển CLOSED → OPEN → HALF_OPEN mà không cần khóa sandbox VNPay/MoMo/PayOS.
 */
class FakePaymentGateway {
    static class FakeGatewayException extends RuntimeException {
        FakeGatewayException(String msg, Throwable cause) { super(msg, cause); }
    }

    private volatile ChaosService.PaymentSettings settings = new ChaosService.PaymentSettings(0, 0, 0);

    void configure(ChaosService.PaymentSettings s) { this.settings = s; }

    ChaosService.PaymentSettings settings() { return settings; }

    String createCheckout() {
        ChaosService.PaymentSettings s = settings;
        int roll = ThreadLocalRandom.current().nextInt(100);
        if (roll < s.timeoutPercent()) {
            try { Thread.sleep(s.timeoutMs()); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            throw new FakeGatewayException("Cổng thanh toán giả: hết thời gian chờ", new TimeoutException());
        }
        if (roll < s.timeoutPercent() + s.failurePercent()) {
            throw new FakeGatewayException("Cổng thanh toán giả: HTTP 502", null);
        }
        return "https://fake-gateway.local/pay/" + Long.toString(System.nanoTime(), 36);
    }
}
