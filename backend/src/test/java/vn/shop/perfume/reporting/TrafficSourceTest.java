package vn.shop.perfume.reporting;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TrafficSourceTest {
    private static String src(String referrer, String utmSource, String utmMedium) {
        return TrackingService.classify(TrackingService.host(referrer), utmSource, utmMedium);
    }

    @Test
    void classifiesReferrerAndUtm() {
        assertThat(src(null, null, null)).isEqualTo("DIRECT");
        assertThat(src("", null, null)).isEqualTo("DIRECT");
        assertThat(src("https://www.google.com.vn/search?q=x", null, null)).isEqualTo("SEARCH");
        assertThat(src("https://coccoc.com/search", null, null)).isEqualTo("SEARCH");
        assertThat(src("https://l.facebook.com/l.php?u=x", null, null)).isEqualTo("SOCIAL");
        assertThat(src("https://zalo.me/abc", null, null)).isEqualTo("SOCIAL");
        assertThat(src("https://t.co/xyz", null, null)).isEqualTo("SOCIAL");
        assertThat(src("https://blog-nuoc-hoa.vn/bai-viet", null, null)).isEqualTo("REFERRAL");
        assertThat(src("https://mail.google.com/", null, null)).isEqualTo("EMAIL");
        assertThat(src(null, "newsletter", "email")).isEqualTo("EMAIL");
        assertThat(src("https://www.facebook.com/", "facebook", "cpc")).isEqualTo("ADS");
        assertThat(src(null, "tiktok", null)).isEqualTo("SOCIAL");
        assertThat(src("not a url %%", null, null)).isEqualTo("DIRECT");
    }
}
