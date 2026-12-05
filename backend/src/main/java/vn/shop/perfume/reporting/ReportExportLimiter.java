package vn.shop.perfume.reporting;

import java.util.concurrent.Semaphore;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import vn.shop.perfume.shared.ApiException;

/**
 * Bulkhead cho xuất Excel/PDF: mỗi file tốn CPU, bộ nhớ (POI/OpenPDF) và một kết nối DB. Giới hạn số lần xuất
 * đồng thời để vài admin bấm xuất liên tục không chiếm hết pool kết nối và làm treo trang của khách.
 * Vượt giới hạn thì trả 503 + Retry-After ngay (không xếp hàng giữ luồng).
 */
@Component
class ReportExportLimiter {
    static final int RETRY_AFTER_SECONDS = 5;
    private final Semaphore permits;
    private final int max;

    ReportExportLimiter(@Value("${app.reports.max-concurrent-exports:2}") int max) {
        this.max = Math.max(1, max);
        this.permits = new Semaphore(this.max);
    }

    <T> T run(Supplier<T> export) {
        if (!permits.tryAcquire()) {
            throw ApiException.unavailable("Đang xuất nhiều báo cáo",
                    "Đang có " + max + " báo cáo được xuất cùng lúc, vui lòng thử lại sau ít giây", RETRY_AFTER_SECONDS);
        }
        try {
            return export.get();
        } finally {
            permits.release();
        }
    }

    /** Cho test: giữ chỗ như đang có một lần xuất chạy. */
    boolean tryHold() { return permits.tryAcquire(); }
    void releaseHold() { permits.release(); }
}
