package vn.shop.perfume.reporting;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.openpdf.text.Document;
import org.openpdf.text.Element;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfWriter;
import org.springframework.stereotype.Component;
import vn.shop.perfume.reporting.DashboardService.DayPoint;
import vn.shop.perfume.reporting.DashboardService.TopProduct;

/**
 * Xuất báo cáo doanh thu: Excel (Apache POI, có công thức SUM để kế toán sửa số vẫn tự cộng) và PDF (OpenPDF).
 * PDF nhúng font Liberation Sans (gói openpdf-fonts-extra, giấy phép SIL OFL) để hiển thị đủ dấu tiếng Việt
 * trên mọi máy, kể cả container Linux không có font hệ thống.
 */
@Component
class RevenueReportExporter {
    private static final DateTimeFormatter D = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private final DashboardService svc;
    private final BaseFont regular;
    private final BaseFont bold;

    RevenueReportExporter(DashboardService svc) {
        this.svc = svc;
        this.regular = font("liberation/LiberationSans-Regular.ttf");
        this.bold = font("liberation/LiberationSans-Bold.ttf");
    }

    record Report(LocalDate from, LocalDate to, List<DayPoint> days, List<TopProduct> top) {
        long revenue() { return days.stream().mapToLong(DayPoint::revenue).sum(); }
        long orders() { return days.stream().mapToLong(DayPoint::orders).sum(); }
        long profit() { return days.stream().mapToLong(DayPoint::grossProfit).sum(); }
    }

    Report load(LocalDate from, LocalDate to) {
        return new Report(from, to, svc.revenue(from, to), svc.topProducts(from, to, 20));
    }

    // ---------- Excel ----------

    byte[] xlsx(LocalDate from, LocalDate to) {
        Report r = load(from, to);
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle head = wb.createCellStyle();
            Font hf = wb.createFont();
            hf.setBold(true);
            head.setFont(hf);
            head.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            head.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            head.setBorderBottom(BorderStyle.THIN);
            CellStyle money = wb.createCellStyle();
            money.setDataFormat(wb.createDataFormat().getFormat("#,##0"));
            CellStyle date = wb.createCellStyle();
            date.setDataFormat(wb.createDataFormat().getFormat("dd/mm/yyyy"));
            CellStyle totalMoney = wb.createCellStyle();
            totalMoney.cloneStyleFrom(money);
            totalMoney.setFont(hf);
            totalMoney.setBorderTop(BorderStyle.THIN);

            Sheet s = wb.createSheet("Doanh thu");
            title(s, "Báo cáo doanh thu " + D.format(from) + " – " + D.format(to), hf);
            header(s.createRow(2), head, "Ngày", "Số đơn", "Doanh thu (đ)", "Lãi gộp (đ)");
            int i = 3;
            for (DayPoint d : r.days()) {
                Row row = s.createRow(i++);
                Cell c = row.createCell(0);
                c.setCellValue(d.day());
                c.setCellStyle(date);
                row.createCell(1).setCellValue(d.orders());
                num(row, 2, d.revenue(), money);
                num(row, 3, d.grossProfit(), money);
            }
            Row total = s.createRow(i);
            Cell lbl = total.createCell(0);
            lbl.setCellValue("Tổng");
            lbl.setCellStyle(totalMoney);
            int last = i; // dòng Excel (1-based) cuối cùng của dữ liệu = i
            for (int col = 1; col <= 3; col++) {
                Cell c = total.createCell(col);
                char L = (char) ('A' + col);
                c.setCellFormula("SUM(" + L + "4:" + L + last + ")");
                c.setCellStyle(totalMoney);
            }
            widths(s, 14, 10, 18, 18);
            s.createFreezePane(0, 3);

            Sheet t = wb.createSheet("Top sản phẩm");
            title(t, "Sản phẩm bán chạy " + D.format(from) + " – " + D.format(to), hf);
            header(t.createRow(2), head, "#", "Sản phẩm", "SKU", "Số lượng", "Doanh thu (đ)");
            int j = 3;
            for (TopProduct p : r.top()) {
                Row row = t.createRow(j);
                row.createCell(0).setCellValue(j - 2);
                row.createCell(1).setCellValue(p.name());
                row.createCell(2).setCellValue(p.sku());
                row.createCell(3).setCellValue(p.qty());
                num(row, 4, p.revenue(), money);
                j++;
            }
            widths(t, 5, 42, 20, 10, 18);

            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void title(Sheet s, String text, Font bold) {
        Cell c = s.createRow(0).createCell(0);
        c.setCellValue(text);
        CellStyle st = s.getWorkbook().createCellStyle();
        st.setFont(bold);
        c.setCellStyle(st);
    }

    private static void header(Row row, CellStyle style, String... names) {
        for (int i = 0; i < names.length; i++) {
            Cell c = row.createCell(i);
            c.setCellValue(names[i]);
            c.setCellStyle(style);
        }
    }

    private static void num(Row row, int col, long v, CellStyle style) {
        Cell c = row.createCell(col);
        c.setCellValue(v);
        c.setCellStyle(style);
    }

    private static void widths(Sheet s, int... chars) {
        for (int i = 0; i < chars.length; i++) s.setColumnWidth(i, chars[i] * 256);
    }

    // ---------- PDF ----------

    byte[] pdf(LocalDate from, LocalDate to) {
        Report r = load(from, to);
        org.openpdf.text.Font h1 = new org.openpdf.text.Font(bold, 16);
        org.openpdf.text.Font h2 = new org.openpdf.text.Font(bold, 12);
        org.openpdf.text.Font th = new org.openpdf.text.Font(bold, 9.5f);
        org.openpdf.text.Font td = new org.openpdf.text.Font(regular, 9.5f);
        org.openpdf.text.Font muted = new org.openpdf.text.Font(regular, 9);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document doc = new Document(PageSize.A4, 40, 40, 40, 40);
        PdfWriter.getInstance(doc, out);
        doc.addTitle("Báo cáo doanh thu");
        doc.open();
        doc.add(new Paragraph("Báo cáo doanh thu", h1));
        doc.add(new Paragraph("Từ " + D.format(from) + " đến " + D.format(to) + " · xuất lúc "
                + TS.format(ZonedDateTime.now(ZoneId.of("Asia/Ho_Chi_Minh"))) + " · không tính đơn đã hủy", muted));
        doc.add(new Paragraph(" "));
        doc.add(new Paragraph("Tổng doanh thu: " + vnd(r.revenue()) + "   ·   Số đơn: " + r.orders()
                + "   ·   Lãi gộp: " + vnd(r.profit()), h2));
        doc.add(new Paragraph(" "));

        PdfPTable days = table(new float[]{3, 2, 4, 4});
        headerRow(days, th, "Ngày", "Số đơn", "Doanh thu", "Lãi gộp");
        for (DayPoint d : r.days()) {
            cell(days, D.format(d.day()), td, Element.ALIGN_LEFT);
            cell(days, String.valueOf(d.orders()), td, Element.ALIGN_RIGHT);
            cell(days, vnd(d.revenue()), td, Element.ALIGN_RIGHT);
            cell(days, vnd(d.grossProfit()), td, Element.ALIGN_RIGHT);
        }
        cell(days, "Tổng", th, Element.ALIGN_LEFT);
        cell(days, String.valueOf(r.orders()), th, Element.ALIGN_RIGHT);
        cell(days, vnd(r.revenue()), th, Element.ALIGN_RIGHT);
        cell(days, vnd(r.profit()), th, Element.ALIGN_RIGHT);
        doc.add(days);

        doc.add(new Paragraph(" "));
        doc.add(new Paragraph("Sản phẩm bán chạy", h2));
        doc.add(new Paragraph(" "));
        PdfPTable top = table(new float[]{1, 8, 5, 2, 4});
        headerRow(top, th, "#", "Sản phẩm", "SKU", "SL", "Doanh thu");
        int n = 1;
        for (TopProduct p : r.top()) {
            cell(top, String.valueOf(n++), td, Element.ALIGN_RIGHT);
            cell(top, p.name(), td, Element.ALIGN_LEFT);
            cell(top, p.sku(), td, Element.ALIGN_LEFT);
            cell(top, String.valueOf(p.qty()), td, Element.ALIGN_RIGHT);
            cell(top, vnd(p.revenue()), td, Element.ALIGN_RIGHT);
        }
        if (r.top().isEmpty()) {
            PdfPCell empty = new PdfPCell(new Phrase("Chưa có đơn trong khoảng này", td));
            empty.setColspan(5);
            top.addCell(empty);
        }
        doc.add(top);
        doc.close();
        return out.toByteArray();
    }

    private static PdfPTable table(float[] widths) {
        PdfPTable t = new PdfPTable(widths);
        t.setWidthPercentage(100);
        t.setHeaderRows(1);
        return t;
    }

    private static void headerRow(PdfPTable t, org.openpdf.text.Font f, String... names) {
        for (String n : names) {
            PdfPCell c = new PdfPCell(new Phrase(n, f));
            c.setGrayFill(0.9f);
            c.setPadding(5);
            t.addCell(c);
        }
    }

    private static void cell(PdfPTable t, String text, org.openpdf.text.Font f, int align) {
        PdfPCell c = new PdfPCell(new Phrase(text, f));
        c.setHorizontalAlignment(align);
        c.setPadding(4);
        t.addCell(c);
    }

    static String vnd(long v) { return String.format("%,d", v).replace(',', '.') + " đ"; }

    private static BaseFont font(String resource) {
        try (InputStream in = RevenueReportExporter.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) throw new IllegalStateException("Thiếu font " + resource + " (openpdf-fonts-extra)");
            return BaseFont.createFont(resource, BaseFont.IDENTITY_H, BaseFont.EMBEDDED, true, in.readAllBytes(), null);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
