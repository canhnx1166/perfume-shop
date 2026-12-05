package vn.shop.perfume.chaos;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ChaosServiceTest {
    final CircuitBreakerRegistry cbs = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
            .slidingWindowSize(10).minimumNumberOfCalls(5).failureRateThreshold(50)
            .waitDurationInOpenState(Duration.ofSeconds(30)).build());
    final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    final ChaosService chaos = new ChaosService(null, cbs, meters);

    @AfterEach
    void cleanup() { chaos.reset(); }

    @Test
    void latencyAndErrorOnlyForMatchingPathsAndClamped() {
        chaos.setLatency(new ChaosService.LatencyRule(List.of("/api/v1/products/**"), 200, 99_999));
        assertThat(chaos.status().latency().maxMs()).isEqualTo(ChaosService.MAX_LATENCY_MS);
        assertThat(chaos.latencyFor("/api/v1/products/abc")).isBetween(200L, (long) ChaosService.MAX_LATENCY_MS);
        assertThat(chaos.latencyFor("/api/v1/brands")).isZero();

        chaos.setError(new ChaosService.ErrorRule(List.of("/api/v1/brands"), 100, 418));
        assertThat(chaos.errorFor("/api/v1/brands")).as("mã lạ đổi thành 500").isEqualTo(500);
        assertThat(chaos.errorFor("/api/v1/products")).isZero();
        assertThat(meters.get("chaos.active").tag("type", "error").gauge().value()).isEqualTo(1.0);

        chaos.reset();
        assertThat(chaos.latencyFor("/api/v1/products/abc")).isZero();
        assertThat(chaos.errorFor("/api/v1/brands")).isZero();
    }

    @Test
    void leakNeverExceedsSafetyCapAndIsReleased() {
        long capMb = chaos.leakCapBytes() / (1024 * 1024);
        // xin gấp đôi trần: chỉ giữ tối đa 60% Xmx (thử từng phần nhỏ để test nhanh)
        long held = chaos.leak((int) Math.min(capMb * 2, 64));
        assertThat(held).isLessThanOrEqualTo(capMb);
        assertThat(chaos.status().leakedMb()).isEqualTo(held);
        chaos.releaseLeak();
        assertThat(chaos.status().leakedMb()).isZero();
    }

    @Test
    void threadsAreCappedAndStoppedByReset() throws Exception {
        chaos.spawnThreads(5, 60);
        assertThat(chaos.status().sleepingThreads()).isEqualTo(5);
        chaos.reset();
        for (int i = 0; i < 50 && chaos.status().sleepingThreads() > 0; i++) Thread.sleep(20);
        assertThat(chaos.status().sleepingThreads()).isZero();
        assertThat(chaos.spawnThreads(ChaosService.MAX_THREADS + 50, 1)).isLessThanOrEqualTo(ChaosService.MAX_THREADS);
    }

    @Test
    void failingFakeGatewayOpensPaymentCircuitAndResetClosesIt() {
        chaos.setPayment(new ChaosService.PaymentSettings(100, 0, 0));
        for (int i = 0; i < 5; i++) assertThat(chaos.callPaymentOnce()).isEqualTo("failed");
        assertThat(chaos.paymentState()).isEqualTo(CircuitBreaker.State.OPEN);
        assertThat(chaos.callPaymentOnce()).as("mạch mở: không gọi cổng").isEqualTo("rejected");
        assertThat(chaos.status().paymentCalls()).containsEntry("failed", 5L).containsEntry("rejected", 1L);

        chaos.reset();
        assertThat(chaos.paymentState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(chaos.callPaymentOnce()).isEqualTo("ok");
    }
}
