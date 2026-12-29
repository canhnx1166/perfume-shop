package vn.shop.perfume.catalog;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * sitemap.xml và robots.txt cho web React (SPA không tự sinh được như Next).
 * Frontend (Vite dev / nginx) chuyển tiếp /sitemap.xml và /robots.txt về đây, nên bot vẫn thấy ở domain web.
 */
@RestController
@RequestMapping("/api/v1/seo")
@Tag(name = "Catalog (public)")
class SeoController {
    private final CatalogQueryService query;
    private final String siteUrl;

    SeoController(CatalogQueryService query, @Value("${app.site-url}") String siteUrl) {
        this.query = query;
        this.siteUrl = siteUrl.replaceAll("/+$", "");
    }

    @GetMapping(value = "/sitemap.xml", produces = MediaType.APPLICATION_XML_VALUE)
    @Operation(summary = "Sitemap: trang chủ + sản phẩm đã xuất bản (URL tuyệt đối theo SITE_URL)")
    ResponseEntity<String> sitemap() {
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">\n")
                .append("  <url><loc>").append(esc(siteUrl + "/")).append("</loc><changefreq>daily</changefreq><priority>1</priority></url>\n");
        for (var e : query.sitemapData()) {
            if (!"product".equals(e.type())) continue;
            xml.append("  <url><loc>").append(esc(siteUrl + e.path())).append("</loc><lastmod>")
                    .append(e.updatedAt()).append("</lastmod><priority>0.8</priority></url>\n");
        }
        xml.append("</urlset>\n");
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS)).body(xml.toString());
    }

    @GetMapping(value = "/robots.txt", produces = MediaType.TEXT_PLAIN_VALUE)
    @Operation(summary = "robots.txt của web: chặn giỏ hàng/thanh toán/quản trị, trỏ tới sitemap")
    ResponseEntity<String> robots() {
        String body = """
                User-Agent: *
                Allow: /
                Disallow: /gio-hang
                Disallow: /thanh-toan
                Disallow: /don-hang
                Disallow: /admin
                Disallow: /api/

                Sitemap: %s/sitemap.xml
                """.formatted(siteUrl);
        return ResponseEntity.ok().cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS)).body(body);
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
