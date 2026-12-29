package vn.shop.perfume.reporting;

import java.net.URI;
import java.util.Locale;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/** Ghi site_events. Nguồn truy cập được phân loại từ referrer + utm ở phiên đầu (SESSION_START). */
@Service
class TrackingService {
    private final JdbcClient jdbc;

    TrackingService(JdbcClient jdbc) { this.jdbc = jdbc; }

    void record(TrackingController.TrackRequest r) {
        String path = r.path();
        if (path != null && (path.startsWith("/admin") || !path.startsWith("/"))) return; // không đếm trang quản trị
        String host = host(r.referrer());
        String source = "SESSION_START".equals(r.type()) ? classify(host, r.utmSource(), r.utmMedium()) : null;
        jdbc.sql("""
                INSERT INTO site_events(visitor_id, type, path, product_slug, source, referrer_host)
                VALUES (:v, :t, :p, :s, :src, :h)""")
                .param("v", r.visitorId()).param("t", r.type()).param("p", path)
                .param("s", "PRODUCT_VIEW".equals(r.type()) ? r.productSlug() : null)
                .param("src", source).param("h", source == null ? null : host)
                .update();
    }

    static String host(String referrer) {
        if (referrer == null || referrer.isBlank()) return null;
        try {
            String h = URI.create(referrer.trim()).getHost();
            if (h == null) return null;
            h = h.toLowerCase(Locale.ROOT);
            if (h.startsWith("www.")) h = h.substring(4);
            return h.length() > 120 ? h.substring(0, 120) : h;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static final String[] SEARCH = {"google", "bing", "coccoc", "yahoo", "duckduckgo", "yandex", "baidu", "ecosia"};
    private static final String[] SOCIAL = {"facebook", "fb", "instagram", "tiktok", "zalo", "youtube", "twitter", "x", "t",
            "threads", "pinterest", "linkedin", "reddit", "messenger"};

    /** DIRECT, SEARCH, SOCIAL, EMAIL, ADS, REFERRAL (frontend không gửi referrer cùng site). */
    static String classify(String host, String utmSource, String utmMedium) {
        String medium = utmMedium == null ? "" : utmMedium.toLowerCase(Locale.ROOT);
        String src = utmSource == null ? "" : utmSource.toLowerCase(Locale.ROOT).trim();
        if (medium.contains("email") || src.contains("email") || src.contains("newsletter")) return "EMAIL";
        if (medium.matches(".*\\b(cpc|ppc|paid|ads?|display)\\b.*")) return "ADS";
        if (host == null && src.isEmpty()) return "DIRECT";
        if (host == null) host = src;
        if (host.startsWith("mail.") || host.startsWith("outlook.") || host.contains(".mail.")) return "EMAIL"; // webmail
        if (matches(host, SEARCH)) return "SEARCH";
        if (matches(host, SOCIAL)) return "SOCIAL";
        return "REFERRAL";
    }

    /** host có nhãn tên miền là một trong names (vd. m.facebook.com, google.com.vn, hoặc chỉ "facebook" từ utm_source). */
    private static boolean matches(String host, String[] names) {
        String[] labels = host.split("\\.");
        for (String n : names) {
            if (labels.length == 1 ? labels[0].equals(n) : java.util.Arrays.asList(labels).subList(0, labels.length - 1).contains(n)) return true;
        }
        return false;
    }
}
