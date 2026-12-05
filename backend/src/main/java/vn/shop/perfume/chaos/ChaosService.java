package vn.shop.perfume.chaos;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.AntPathMatcher;

/**
 * Bộ tạo sự cố cho demo giám sát (Prometheus/Grafana). Mọi tham số đều có trần an toàn, reset() tắt hết.
 * Chỉ tồn tại khi chạy profile "chaos" (xem ChaosConfig), không bao giờ ở prod.
 */
public class ChaosService {
    private static final Logger log = LoggerFactory.getLogger(ChaosService.class);

    static final int MAX_LATENCY_MS = 10_000;
    static final double MAX_LEAK_RATIO = 0.6;
    static final int MAX_THREADS = 1_000;
    static final int MAX_SECONDS = 600;
    static final int MAX_DB_CONNECTIONS = 50;
    static final int MAX_DB_SECONDS = 120;
    static final int MAX_PAYMENT_CALLS = 500;
    private static final int MB = 1024 * 1024;

    public record LatencyRule(List<String> patterns, int minMs, int maxMs) {}
    public record ErrorRule(List<String> patterns, int percent, int status) {}
    public record PaymentSettings(int failurePercent, int timeoutPercent, int timeoutMs) {}
    public record Status(LatencyRule latency, ErrorRule error, long leakedMb, long leakCapMb, boolean gcPressure,
                         int sleepingThreads, int dbHolders, PaymentSettings payment, String paymentCircuit,
                         Map<String, Long> paymentCalls) {}

    private final DataSource dataSource;
    private final CircuitBreaker paymentCb;
    private final FakePaymentGateway fakeGateway = new FakePaymentGateway();
    private final AntPathMatcher matcher = new AntPathMatcher();
    private final long maxHeap;

    private final AtomicReference<LatencyRule> latency = new AtomicReference<>();
    private final AtomicReference<ErrorRule> error = new AtomicReference<>();
    private final List<byte[]> leak = Collections.synchronizedList(new ArrayList<>());
    private final AtomicLong leakedBytes = new AtomicLong();
    private volatile Instant gcUntil = Instant.EPOCH;
    private final Set<Thread> sleepers = ConcurrentHashMap.newKeySet();
    private final Set<Statement> dbStatements = ConcurrentHashMap.newKeySet();
    private final AtomicInteger dbHolders = new AtomicInteger();
    private volatile Thread paymentBurst;
    private final Map<String, Counter> paymentCounters = new ConcurrentHashMap<>();
    private final MeterRegistry meters;

    public ChaosService(DataSource dataSource, CircuitBreakerRegistry cbs, MeterRegistry meters) {
        this.dataSource = dataSource;
        // cùng circuit breaker "payment" mà VNPay/MoMo/PayOS dùng, nên Grafana thấy đúng trạng thái
        this.paymentCb = cbs.circuitBreaker("payment");
        this.meters = meters;
        this.maxHeap = Runtime.getRuntime().maxMemory();
        Gauge.builder("chaos.active", () -> latency.get() != null ? 1 : 0).tag("type", "latency").register(meters);
        Gauge.builder("chaos.active", () -> error.get() != null ? 1 : 0).tag("type", "error").register(meters);
        Gauge.builder("chaos.active", () -> leakedBytes.get() > 0 ? 1 : 0).tag("type", "leak").register(meters);
        Gauge.builder("chaos.active", () -> gcActive() ? 1 : 0).tag("type", "gc").register(meters);
        Gauge.builder("chaos.active", () -> sleepers.isEmpty() ? 0 : 1).tag("type", "threads").register(meters);
        Gauge.builder("chaos.active", () -> dbHolders.get() > 0 ? 1 : 0).tag("type", "db").register(meters);
        Gauge.builder("chaos.active", () -> paymentRunning() || fakeGateway.settings().failurePercent() > 0 ? 1 : 0)
                .tag("type", "payment").register(meters);
        Gauge.builder("chaos.leak.bytes", leakedBytes, AtomicLong::get).baseUnit("bytes").register(meters);
    }

    // ---------- độ trễ / lỗi theo URI (ChaosInterceptor đọc) ----------

    public void setLatency(LatencyRule rule) {
        if (rule == null || rule.patterns() == null || rule.patterns().isEmpty()) { latency.set(null); return; }
        int min = Math.clamp(rule.minMs(), 0, MAX_LATENCY_MS);
        int max = Math.clamp(Math.max(rule.maxMs(), min), min, MAX_LATENCY_MS);
        latency.set(new LatencyRule(List.copyOf(rule.patterns()), min, max));
        log.warn("CHAOS: chèn độ trễ {}–{} ms cho {}", min, max, rule.patterns());
    }

    public void setError(ErrorRule rule) {
        if (rule == null || rule.patterns() == null || rule.patterns().isEmpty() || rule.percent() <= 0) { error.set(null); return; }
        int status = Set.of(500, 502, 503, 504).contains(rule.status()) ? rule.status() : 500;
        error.set(new ErrorRule(List.copyOf(rule.patterns()), Math.clamp(rule.percent(), 0, 100), status));
        log.warn("CHAOS: trả lỗi {} cho {}% request {}", status, rule.percent(), rule.patterns());
    }

    /** Số ms cần ngủ cho request này (0 nếu không khớp). */
    long latencyFor(String path) {
        LatencyRule r = latency.get();
        if (r == null || !matches(r.patterns(), path)) return 0;
        return r.minMs() == r.maxMs() ? r.minMs() : ThreadLocalRandom.current().nextLong(r.minMs(), r.maxMs() + 1L);
    }

    /** Mã lỗi cần trả (0 nếu không). */
    int errorFor(String path) {
        ErrorRule r = error.get();
        if (r == null || !matches(r.patterns(), path)) return 0;
        return ThreadLocalRandom.current().nextInt(100) < r.percent() ? r.status() : 0;
    }

    private boolean matches(List<String> patterns, String path) {
        for (String p : patterns) if (matcher.match(p, path)) return true;
        return false;
    }

    // ---------- bộ nhớ ----------

    long leakCapBytes() { return (long) (maxHeap * MAX_LEAK_RATIO); }

    /** Giữ lại thêm mb MB trong heap (giả lập rò rỉ), không vượt 60% Xmx. Trả về số MB đang giữ. */
    public long leak(int mb) {
        int added = 0;
        for (int i = 0; i < Math.max(mb, 0); i++) {
            if (leakedBytes.get() + MB > leakCapBytes()) {
                log.warn("CHAOS: đã chạm trần rò rỉ {} MB", leakCapBytes() / MB);
                break;
            }
            leak.add(new byte[MB]);
            leakedBytes.addAndGet(MB);
            added++;
        }
        if (added > 0) log.warn("CHAOS: giữ thêm {} MB, tổng {} MB", added, leakedBytes.get() / MB);
        return leakedBytes.get() / MB;
    }

    public void releaseLeak() {
        leak.clear();
        leakedBytes.set(0);
    }

    /** Tạo rác liên tục trong seconds giây để GC chạy dày (jvm_gc_pause_seconds tăng). */
    public void gcPressure(int seconds) {
        gcUntil = Instant.now().plusSeconds(Math.clamp(seconds, 1, MAX_SECONDS));
        log.warn("CHAOS: tạo áp lực GC tới {}", gcUntil);
        for (int t = 0; t < 2; t++) {
            Thread.ofPlatform().daemon().name("chaos-gc-" + t).start(() -> {
                byte[][] ring = new byte[256][];
                int i = 0;
                while (gcActive()) {
                    // giữ một vòng 256 mảng: một phần sống đủ lâu để lên old gen, buộc cả GC lớn
                    ring[i++ % ring.length] = new byte[64 * 1024 + ThreadLocalRandom.current().nextInt(192 * 1024)];
                    if ((i & 1023) == 0) Thread.onSpinWait();
                }
            });
        }
    }

    boolean gcActive() { return Instant.now().isBefore(gcUntil); }

    // ---------- luồng ----------

    public int spawnThreads(int count, int seconds) {
        int n = Math.clamp(count, 0, MAX_THREADS - sleepers.size());
        long ms = Duration.ofSeconds(Math.clamp(seconds, 1, MAX_SECONDS)).toMillis();
        for (int i = 0; i < n; i++) {
            Thread t = Thread.ofPlatform().daemon().name("chaos-sleeper-" + i).unstarted(() -> {
                try { Thread.sleep(ms); } catch (InterruptedException ignored) { }
                finally { sleepers.remove(Thread.currentThread()); }
            });
            sleepers.add(t);
            t.start();
        }
        log.warn("CHAOS: tạo {} luồng ngủ {} s (đang có {})", n, ms / 1000, sleepers.size());
        return sleepers.size();
    }

    // ---------- database ----------

    /** Giữ count kết nối Hikari bằng pg_sleep(seconds). count >= pool size thì request khác phải chờ (pending). */
    public int holdDbConnections(int count, int seconds) {
        int n = Math.clamp(count, 0, MAX_DB_CONNECTIONS);
        int s = Math.clamp(seconds, 1, MAX_DB_SECONDS);
        for (int i = 0; i < n; i++) {
            Thread.ofPlatform().daemon().name("chaos-db-" + i).start(() -> {
                dbHolders.incrementAndGet();
                try (Connection c = dataSource.getConnection(); Statement st = c.createStatement()) {
                    dbStatements.add(st);
                    try { st.execute("SELECT pg_sleep(" + s + ")"); } finally { dbStatements.remove(st); }
                } catch (Exception e) {
                    log.info("CHAOS: luồng giữ DB kết thúc: {}", e.getMessage());
                } finally {
                    dbHolders.decrementAndGet();
                }
            });
        }
        log.warn("CHAOS: giữ {} kết nối DB trong {} s", n, s);
        return n;
    }

    // ---------- cổng thanh toán giả ----------

    public void setPayment(PaymentSettings p) {
        fakeGateway.configure(new PaymentSettings(Math.clamp(p.failurePercent(), 0, 100),
                Math.clamp(p.timeoutPercent(), 0, 100), Math.clamp(p.timeoutMs(), 0, 10_000)));
    }

    /** Gọi cổng giả calls lần qua circuit breaker "payment", cách nhau intervalMs. */
    public void paymentBurst(int calls, int intervalMs) {
        int n = Math.clamp(calls, 1, MAX_PAYMENT_CALLS);
        long gap = Math.clamp(intervalMs, 20, 5_000);
        Thread old = paymentBurst;
        if (old != null) old.interrupt();
        paymentBurst = Thread.ofPlatform().daemon().name("chaos-payment").start(() -> {
            for (int i = 0; i < n && !Thread.currentThread().isInterrupted(); i++) {
                callPaymentOnce();
                try { Thread.sleep(gap); } catch (InterruptedException e) { return; }
            }
        });
        log.warn("CHAOS: gọi cổng thanh toán giả {} lần, lỗi {}%, timeout {}%", n,
                fakeGateway.settings().failurePercent(), fakeGateway.settings().timeoutPercent());
    }

    /** Một lần gọi; trả về kết quả: ok | failed | rejected (mạch mở, không gọi mạng). */
    String callPaymentOnce() {
        String result;
        try {
            paymentCb.executeSupplier(fakeGateway::createCheckout);
            result = "ok";
        } catch (CallNotPermittedException e) {
            result = "rejected";
        } catch (RuntimeException e) {
            result = "failed";
        }
        paymentCounters.computeIfAbsent(result, r -> Counter.builder("chaos.payment.calls").tag("result", r).register(meters))
                .increment();
        return result;
    }

    boolean paymentRunning() { Thread t = paymentBurst; return t != null && t.isAlive(); }

    CircuitBreaker.State paymentState() { return paymentCb.getState(); }

    // ---------- tổng hợp ----------

    public Status status() {
        Map<String, Long> calls = new java.util.TreeMap<>();
        paymentCounters.forEach((k, c) -> calls.put(k, (long) c.count()));
        return new Status(latency.get(), error.get(), leakedBytes.get() / MB, leakCapBytes() / MB, gcActive(),
                sleepers.size(), dbHolders.get(), fakeGateway.settings(), paymentCb.getState().name(), calls);
    }

    /** Tắt mọi sự cố, giải phóng bộ nhớ/luồng/kết nối, đóng lại mạch thanh toán. */
    public void reset() {
        latency.set(null);
        error.set(null);
        releaseLeak();
        gcUntil = Instant.EPOCH;
        sleepers.forEach(Thread::interrupt);
        for (Statement st : dbStatements) {
            try { st.cancel(); } catch (Exception ignored) { }
        }
        Thread p = paymentBurst;
        if (p != null) p.interrupt();
        fakeGateway.configure(new PaymentSettings(0, 0, 0));
        paymentCb.reset();
        log.warn("CHAOS: đã reset mọi sự cố");
    }
}
