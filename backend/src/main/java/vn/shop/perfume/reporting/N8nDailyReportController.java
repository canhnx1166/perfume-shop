package vn.shop.perfume.reporting;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import vn.shop.perfume.shared.ApiException;

/**
 * Báo cáo trong ngày cho workflow "tóm tắt doanh thu" của n8n (Schedule Trigger gọi lúc 21:00).
 * Không dùng JWT admin: n8n gửi header X-Webhook-Secret = N8N_WEBHOOK_SECRET (cùng secret backend gửi webhook đi).
 * Chỉ bật khi có secret.
 */
@RestController
@ConditionalOnExpression("'${app.n8n.secret:}' != ''")
@Tag(name = "n8n")
class N8nDailyReportController {
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private final DashboardService svc;
    private final byte[] secret;

    N8nDailyReportController(DashboardService svc, @Value("${app.n8n.secret}") String secret) {
        this.svc = svc;
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
    }

    record DailyReport(LocalDate date, DashboardService.Summary summary,
                       List<DashboardService.TopProduct> topProducts, List<DashboardService.LowStock> lowStock) {}

    @GetMapping("/api/v1/integration/n8n/daily-report")
    @Operation(summary = "Doanh thu hôm nay, top 5 sản phẩm, hàng sắp hết. Header X-Webhook-Secret bắt buộc.")
    DailyReport dailyReport(@RequestHeader(value = "X-Webhook-Secret", required = false) String given) {
        if (given == null || !MessageDigest.isEqual(secret, given.getBytes(StandardCharsets.UTF_8))) {
            throw ApiException.unauthorized("Sai X-Webhook-Secret");
        }
        LocalDate today = LocalDate.now(VN);
        return new DailyReport(today, svc.refreshSummary(), svc.topProducts(today, today, 5), svc.lowStock(null));
    }
}
