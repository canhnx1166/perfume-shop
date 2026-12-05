package vn.shop.perfume.payment;

import java.util.function.Supplier;

/** Bọc lời gọi mạng tới cổng thanh toán (Resilience4j circuit breaker, xem PaymentConfig). */
interface ResilientCall {
    <T> T call(Supplier<T> call);
}
