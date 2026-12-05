package vn.shop.perfume.reporting;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Làm mới số liệu Tổng quan mỗi phút để admin mở trang không phải chờ truy vấn.
 * ShedLock: khi cache dùng chung (Redis) chỉ một instance chạy; với Caffeine mỗi instance tự giữ bản của mình.
 */
@Component
@ConditionalOnProperty(name = "app.reports.refresh.enabled", havingValue = "true", matchIfMissing = true)
class ReportCacheRefresher {
    private final DashboardService dashboard;

    ReportCacheRefresher(DashboardService dashboard) { this.dashboard = dashboard; }

    @Scheduled(fixedDelayString = "${app.reports.refresh.interval:PT1M}", initialDelayString = "PT20S")
    @SchedulerLock(name = "dashboardRefresh", lockAtMostFor = "PT50S", lockAtLeastFor = "PT10S")
    void refresh() {
        dashboard.refreshSummary();
    }
}
