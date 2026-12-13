package vn.shop.perfume.order;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Dọn giỏ hàng khách vãng lai bỏ quên bằng PROCEDURE sp_cleanup_expired_carts (V3__db_functions.sql).
 * Procedure tự COMMIT theo lô nên phải gọi NGOÀI transaction của Spring (class này cố ý không có @Transactional).
 */
@Component
public class CartCleanupJob {
    private static final Logger log = LoggerFactory.getLogger(CartCleanupJob.class);
    private final JdbcClient jdbc;
    private final int days;

    CartCleanupJob(JdbcClient jdbc, @Value("${app.carts.expire-days:30}") int days) { this.jdbc = jdbc; this.days = days; }

    /** Mỗi ngày 3h sáng (giờ VN). */
    @Scheduled(cron = "0 0 3 * * *", zone = "Asia/Ho_Chi_Minh")
    @SchedulerLock(name = "cartCleanup", lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
    void nightly() {
        int n = cleanup(days, 500);
        if (n > 0) log.info("Đã xóa {} giỏ hàng khách vãng lai quá {} ngày", n, days);
    }

    /** Trả về số giỏ đã xóa (tham số INOUT p_deleted của procedure). */
    public int cleanup(int olderThanDays, int batchSize) {
        return jdbc.sql("CALL sp_cleanup_expired_carts(:d, :b, 0)")
                .param("d", Math.max(olderThanDays, 1)).param("b", Math.clamp(batchSize, 1, 10_000))
                .query(Integer.class).single();
    }
}
