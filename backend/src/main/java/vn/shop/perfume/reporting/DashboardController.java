package vn.shop.perfume.reporting;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasAnyRole('ADMIN','STAFF')")
@SecurityRequirement(name = "bearer")
@Tag(name = "Dashboard (admin)")
class DashboardController {
    private final DashboardService svc;
    private final OverviewService overview;
    private final RevenueReportExporter exporter;
    private final ReportExportLimiter limiter;

    DashboardController(DashboardService svc, OverviewService overview, RevenueReportExporter exporter, ReportExportLimiter limiter) {
        this.svc = svc; this.overview = overview; this.exporter = exporter; this.limiter = limiter;
    }

    /** KPI so với kỳ trước, mục tiêu tháng, danh mục, tỉnh/thành, phễu chuyển đổi, nguồn truy cập (N ngày gần nhất). */
    @GetMapping("/dashboard/overview")
    OverviewService.Overview overview(@RequestParam(defaultValue = "7") int days) { return overview.overview(days); }

    record TargetRequest(@jakarta.validation.constraints.NotBlank String month, @jakarta.validation.constraints.Positive long amount) {}

    /** Đặt mục tiêu doanh thu tháng (yyyy-MM). Chỉ ADMIN. */
    @PutMapping("/dashboard/target")
    @PreAuthorize("hasRole('ADMIN')")
    OverviewService.Monthly setTarget(@jakarta.validation.Valid @RequestBody TargetRequest req) {
        return overview.setTarget(req.month(), req.amount(), vn.shop.perfume.shared.CurrentUser.subject().orElse(null));
    }

    @GetMapping("/dashboard/summary")
    DashboardService.Summary summary() { return svc.summary(); }

    @GetMapping("/reports/daily")
    List<DashboardService.DayPoint> daily(@RequestParam(defaultValue = "14") int days) { return svc.daily(days); }

    @GetMapping("/reports/top-products")
    List<DashboardService.TopProduct> top(@RequestParam(defaultValue = "30") int days, @RequestParam(defaultValue = "10") int limit) {
        return svc.topProducts(days, limit);
    }

    /** Doanh thu theo ngày trong khoảng tùy chọn (function fn_revenue_by_day). */
    @GetMapping("/reports/revenue")
    List<DashboardService.DayPoint> revenue(@RequestParam LocalDate from, @RequestParam LocalDate to) {
        return svc.revenue(from, to);
    }

    /** Hàng sắp hết (function fn_low_stock). Bỏ threshold = dùng ngưỡng riêng từng biến thể. */
    @GetMapping("/reports/low-stock")
    List<DashboardService.LowStock> lowStock(@RequestParam(required = false) Integer threshold) {
        return svc.lowStock(threshold);
    }

    /** Excel doanh thu theo ngày + top sản phẩm (Apache POI). */
    @GetMapping("/reports/revenue.xlsx")
    ResponseEntity<byte[]> revenueXlsx(@RequestParam LocalDate from, @RequestParam LocalDate to) {
        return file(limiter.run(() -> exporter.xlsx(from, to)), "doanh-thu_" + from + "_" + to + ".xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    }

    /** PDF doanh thu (OpenPDF, font nhúng có dấu tiếng Việt). */
    @GetMapping("/reports/revenue.pdf")
    ResponseEntity<byte[]> revenuePdf(@RequestParam LocalDate from, @RequestParam LocalDate to) {
        return file(limiter.run(() -> exporter.pdf(from, to)), "doanh-thu_" + from + "_" + to + ".pdf", MediaType.APPLICATION_PDF_VALUE);
    }

    private static ResponseEntity<byte[]> file(byte[] body, String name, String type) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(type))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
                .body(body);
    }
}
