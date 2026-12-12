package vn.shop.perfume;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.SimpleLock;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.simple.JdbcClient;

/** ShedLock: một khóa chỉ cấp cho một bên; job hủy đơn quá hạn mặc định không được tạo. */
class SchedulerLockIntegrationTest extends AbstractIntegrationTest {
    @Autowired LockProvider lockProvider;
    @Autowired JdbcClient jdbc;
    @Autowired ApplicationContext ctx;

    @Test
    void lockIsExclusiveAndStoredInTable() {
        String name = "test-" + System.nanoTime();
        var cfg = new LockConfiguration(Instant.now(), name, Duration.ofMinutes(1), Duration.ZERO);
        Optional<SimpleLock> first = lockProvider.lock(cfg);
        assertThat(first).isPresent();
        assertThat(lockProvider.lock(cfg)).as("instance thứ hai không lấy được khóa").isEmpty();
        assertThat(jdbc.sql("SELECT count(*) FROM shedlock WHERE name = :n").param("n", name)
                .query(Long.class).single()).isEqualTo(1L);
        first.get().unlock();
        lockProvider.lock(cfg).ifPresent(SimpleLock::unlock);
        jdbc.sql("DELETE FROM shedlock WHERE name = :n").param("n", name).update();
    }

    @Test
    void pendingPaymentCancellerEnabledByDefault() {
        // Có thanh toán trả trước: đơn bỏ dở phải tự hủy để trả kho (tắt bằng ORDER_AUTO_CANCEL=false)
        assertThat(ctx.containsBean("pendingPaymentCanceller")).isTrue();
    }
}
