package vn.shop.perfume.chaos;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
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
 * Giả lập sự cố trên chính hệ thống đang chạy: chèn độ trễ/lỗi vào API thật, giữ bộ nhớ (giả rò rỉ), giữ kết nối
 * trong pool Hikari của app, tạo luồng. Áp lực GC/DB còn lại tạo bằng chức năng thật (xuất báo cáo, đặt đơn) từ
 * k6/scripts. Cổng thanh toán lỗi dùng adapter PayOS thật trỏ tới stub (xem README). Mọi tham số có trần, reset() tắt hết.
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
    private static final int MB = 1024 * 1024;

    public record LatencyRule(List<String> patterns, int minMs, int maxMs) {}
    public record ErrorRule(List<String> patterns, int percent, int status) {}
    public record Status(LatencyRule latency, ErrorRule error, long leakedMb, long leakCapMb,
                         int sleepingThreads, int dbHolders, int dbPoolMax, String paymentCircuit) {}

    private final DataSource dataSource;
    private final CircuitBreaker paymentCb;
    private final AntPathMatcher matcher = new AntPathMatcher();
    private final long maxHeap;

    private final AtomicReference<LatencyRule> latency = new AtomicReference<>();
    private final AtomicReference<ErrorRule> error = new AtomicReference<>();
    private final List<byte[]> leak = Collections.synchronizedList(new ArrayList<>());
    private final AtomicLong leakedBytes = new AtomicLong();
    private final Set<Thread> sleepers = ConcurrentHashMap.newKeySet();
    private final Set<Statement> dbStatements = ConcurrentHashMap.newKeySet();
    private final AtomicInteger dbHolders = new AtomicInteger();

    public ChaosService(DataSource dataSource, CircuitBreakerRegistry cbs, MeterRegistry meters) {
        this.dataSource = dataSource;
        // cùng circuit breaker "payment" mà VNPay/MoMo/PayOS dùng, nên Grafana thấy đúng trạng thái
        this.paymentCb = cbs.circuitBreaker("payment");
        this.maxHeap = Runtime.getRuntime().maxMemory();
        Gauge.builder("chaos.active", () -> latency.get() != null ? 1 : 0).tag("type", "latency").register(meters);
        Gauge.builder("chaos.active", () -> error.get() != null ? 1 : 0).tag("type", "error").register(meters);
        Gauge.builder("chaos.active", () -> leakedBytes.get() > 0 ? 1 : 0).tag("type", "leak").register(meters);
        Gauge.builder("chaos.active", () -> sleepers.isEmpty() ? 0 : 1).tag("type", "threads").register(meters);
        Gauge.builder("chaos.active", () -> dbHolders.get() > 0 ? 1 : 0).tag("type", "db").register(meters);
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

    /** Trạng thái circuit breaker "payment" của adapter thanh toán thật. */
    CircuitBreaker.State paymentState() { return paymentCb.getState(); }

    // ---------- tổng hợp ----------

    public Status status() {
        return new Status(latency.get(), error.get(), leakedBytes.get() / MB, leakCapBytes() / MB,
                sleepers.size(), dbHolders.get(), dbPoolMax(), paymentCb.getState().name());
    }

    int dbPoolMax() {
        try {
            return dataSource != null && dataSource.isWrapperFor(com.zaxxer.hikari.HikariDataSource.class)
                    ? dataSource.unwrap(com.zaxxer.hikari.HikariDataSource.class).getMaximumPoolSize() : 0;
        } catch (java.sql.SQLException e) {
            return 0;
        }
    }

    /** Tắt mọi sự cố, giải phóng bộ nhớ/luồng/kết nối. Mạch thanh toán tự hồi phục khi cổng ổn (không ép đóng). */
    public void reset() {
        latency.set(null);
        error.set(null);
        releaseLeak();
        sleepers.forEach(Thread::interrupt);
        for (Statement st : dbStatements) {
            try { st.cancel(); } catch (Exception ignored) { }
        }
        log.warn("CHAOS: đã reset mọi sự cố");
    }
}
