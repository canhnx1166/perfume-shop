package vn.shop.perfume.auth;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.stereotype.Component;

/**
 * Ai được đọc /actuator/prometheus, /actuator/metrics: request từ chính máy chủ (localhost), tài khoản ADMIN,
 * hoặc Basic auth bằng tài khoản scrape riêng (cho Prometheus chạy trong Docker, đi vào qua host.docker.internal).
 * Không đặt METRICS_PASSWORD thì cách thứ ba tắt.
 */
@Component
class MetricsAccess implements AuthorizationManager<RequestAuthorizationContext> {
    private final String user;
    private final String password;

    MetricsAccess(@Value("${app.metrics.scrape-user:prometheus}") String user,
                  @Value("${app.metrics.scrape-password:}") String password) {
        this.user = user;
        this.password = password;
    }

    @Override
    public AuthorizationResult authorize(Supplier<? extends Authentication> authentication, RequestAuthorizationContext ctx) {
        HttpServletRequest req = ctx.getRequest();
        return new AuthorizationDecision(isLoopback(req.getRemoteAddr()) || isAdmin(authentication.get()) || validBasic(req));
    }

    private static boolean isLoopback(String addr) {
        try {
            return InetAddress.getByName(addr).isLoopbackAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }

    private static boolean isAdmin(Authentication a) {
        return a != null && a.isAuthenticated() && a.getAuthorities().stream().anyMatch(g -> "ROLE_ADMIN".equals(g.getAuthority()));
    }

    private boolean validBasic(HttpServletRequest req) {
        String h = req.getHeader("Authorization");
        if (password.isBlank() || h == null || !h.regionMatches(true, 0, "Basic ", 0, 6)) return false;
        String decoded;
        try {
            decoded = new String(Base64.getDecoder().decode(h.substring(6).trim()), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return false;
        }
        return MessageDigest.isEqual(decoded.getBytes(StandardCharsets.UTF_8), (user + ":" + password).getBytes(StandardCharsets.UTF_8));
    }
}
