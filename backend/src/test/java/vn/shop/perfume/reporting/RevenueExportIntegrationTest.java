package vn.shop.perfume.reporting;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.json.JsonMapper;
import vn.shop.perfume.AbstractIntegrationTest;

/** Xuất Excel/PDF doanh thu: chỉ admin, file mở được, số khớp API JSON, PDF giữ đủ dấu tiếng Việt. */
class RevenueExportIntegrationTest extends AbstractIntegrationTest {
    @Value("${local.server.port}") int port;
    @Autowired JsonMapper json;
    @Autowired DashboardService dashboard;
    @Autowired ReportExportLimiter limiter;
    final HttpClient http = HttpClient.newHttpClient();

    String token() throws Exception {
        var r = http.send(HttpRequest.newBuilder(URI.create(base() + "/api/v1/auth/login")).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"email\":\"admin@test.local\",\"password\":\"admin-password-123\"}")).build(),
                HttpResponse.BodyHandlers.ofString());
        return json.readTree(r.body()).get("accessToken").asString();
    }

    String base() { return "http://localhost:" + port; }

    HttpResponse<byte[]> get(String path, String token) throws Exception {
        var b = HttpRequest.newBuilder(URI.create(base() + path));
        if (token != null) b.header("Authorization", "Bearer " + token);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    @Test
    void excelAndPdfExports() throws Exception {
        LocalDate to = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")), from = to.minusDays(6);
        String q = "?from=" + from + "&to=" + to;
        assertThat(get("/api/v1/admin/reports/revenue.xlsx" + q, null).statusCode()).isEqualTo(401);

        String token = token();
        long expectedRevenue = dashboard.revenue(from, to).stream().mapToLong(DashboardService.DayPoint::revenue).sum();

        var xlsx = get("/api/v1/admin/reports/revenue.xlsx" + q, token);
        assertThat(xlsx.statusCode()).isEqualTo(200);
        assertThat(xlsx.headers().firstValue("Content-Disposition").orElse("")).contains("attachment", ".xlsx");
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx.body()))) {
            Sheet s = wb.getSheet("Doanh thu");
            assertThat(s).isNotNull();
            assertThat(wb.getSheet("Top sản phẩm")).isNotNull();
            assertThat(s.getRow(0).getCell(0).getStringCellValue()).startsWith("Báo cáo doanh thu");
            assertThat(s.getLastRowNum()).isEqualTo(3 + 7); // tiêu đề, trống, header, 7 ngày, dòng tổng
            var total = s.getRow(10).getCell(2);
            assertThat(total.getCellFormula()).isEqualTo("SUM(C4:C10)");
            wb.getCreationHelper().createFormulaEvaluator().evaluateFormulaCell(total);
            assertThat((long) total.getNumericCellValue()).isEqualTo(expectedRevenue);
        }

        var pdf = get("/api/v1/admin/reports/revenue.pdf" + q, token);
        assertThat(pdf.statusCode()).isEqualTo(200);
        assertThat(pdf.headers().firstValue("Content-Type").orElse("")).isEqualTo("application/pdf");
        assertThat(new String(pdf.body(), 0, 5)).isEqualTo("%PDF-");
        PdfReader reader = new PdfReader(pdf.body());
        String text = new PdfTextExtractor(reader).getTextFromPage(1);
        reader.close();
        assertThat(text).contains("Báo cáo doanh thu", "Sản phẩm bán chạy", "Tổng doanh thu", RevenueReportExporter.vnd(expectedRevenue));
    }

    @Test
    void tooManyConcurrentExportsGet503WithRetryAfter() throws Exception {
        LocalDate to = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")), from = to.minusDays(6);
        String token = token();
        int held = 0;
        while (limiter.tryHold()) held++; // giả như đang có đủ số lần xuất chạy cùng lúc
        try {
            var busy = get("/api/v1/admin/reports/revenue.pdf?from=" + from + "&to=" + to, token);
            assertThat(busy.statusCode()).isEqualTo(503);
            assertThat(busy.headers().firstValue("Retry-After")).hasValue("5");
        } finally {
            for (int i = 0; i < held; i++) limiter.releaseHold();
        }
        assertThat(held).as("mặc định 2 lần xuất đồng thời").isEqualTo(2);
        assertThat(get("/api/v1/admin/reports/revenue.pdf?from=" + from + "&to=" + to, token).statusCode()).isEqualTo(200);
    }
}
