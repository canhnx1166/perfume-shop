package vn.shop.perfume.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

/** Ai được đọc /actuator/prometheus: localhost, ADMIN, hoặc Basic đúng; khách hàng từ IP ngoài thì không. */
class MetricsAccessTest {
    final MetricsAccess access = new MetricsAccess("prometheus", "s3cret-test");

    boolean allowed(String ip, Authentication auth, String authorization) {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/actuator/prometheus");
        req.setRemoteAddr(ip);
        if (authorization != null) req.addHeader("Authorization", authorization);
        return access.authorize(() -> auth, new RequestAuthorizationContext(req)).isGranted();
    }

    static String basic(String up) { return "Basic " + Base64.getEncoder().encodeToString(up.getBytes(StandardCharsets.UTF_8)); }

    @Test
    void rules() {
        assertThat(allowed("127.0.0.1", null, null)).isTrue();
        assertThat(allowed("0:0:0:0:0:0:0:1", null, null)).isTrue();
        assertThat(allowed("172.17.0.3", null, null)).isFalse();
        assertThat(allowed("172.17.0.3", null, basic("prometheus:s3cret-test"))).isTrue();
        assertThat(allowed("172.17.0.3", null, basic("prometheus:wrong"))).isFalse();
        assertThat(allowed("172.17.0.3", new TestingAuthenticationToken("a", null, "ROLE_ADMIN"), null)).isTrue();
        assertThat(allowed("172.17.0.3", new TestingAuthenticationToken("c", null, "ROLE_CUSTOMER"), null)).isFalse();
        assertThat(new MetricsAccess("prometheus", "").authorize(() -> null, ctx("172.17.0.3", basic("prometheus:"))).isGranted())
                .as("không đặt mật khẩu thì Basic bị tắt").isFalse();
    }

    static RequestAuthorizationContext ctx(String ip, String authorization) {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/actuator/prometheus");
        req.setRemoteAddr(ip);
        req.addHeader("Authorization", authorization);
        return new RequestAuthorizationContext(req);
    }
}
