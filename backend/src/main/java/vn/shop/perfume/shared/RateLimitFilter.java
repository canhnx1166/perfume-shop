package vn.shop.perfume.shared;

import io.github.bucket4j.BucketConfiguration;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.MediaType;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.filter.ServerHttpObservationFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Bucket4j: vượt giới hạn trả 429 dạng ProblemDetail kèm Retry-After. Chạy trước Spring Security
 * nên chặn được cả dò mật khẩu ở /auth/login. Khóa bucket = tên luật + IP khách.
 */
class RateLimitFilter extends OncePerRequestFilter {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final AntPathMatcher matcher = new AntPathMatcher();
    private final List<RateLimitProperties.Rule> rules;
    private final Map<String, BucketConfiguration> configs = new LinkedHashMap<>();
    private final Set<String> trusted;
    private final RateLimiter limiter;

    RateLimitFilter(RateLimitProperties props, RateLimiter limiter) {
        this.rules = props.rules() == null ? List.of() : props.rules();
        this.trusted = props.trustedProxies() == null ? Set.of() : Set.copyOf(props.trustedProxies());
        this.limiter = limiter;
        for (var r : rules) {
            configs.put(r.name(), BucketConfiguration.builder()
                    .addLimit(l -> l.capacity(r.capacity()).refillGreedy(r.capacity(), r.period()))
                    .build());
        }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws ServletException, IOException {
        String path = req.getRequestURI();
        for (var rule : rules) {
            if (!rule.method().equalsIgnoreCase(req.getMethod()) || !matcher.match(rule.path(), path)) continue;
            RateLimiter.Result r = limiter.tryConsume("rl:" + rule.name() + ":" + clientIp(req), configs.get(rule.name()));
            res.setHeader("X-RateLimit-Remaining", String.valueOf(r.remaining()));
            if (!r.allowed()) {
                // filter chạy trước Spring MVC: gắn route cho observation để metric có uri thật thay vì "UNKNOWN"
                ServerHttpObservationFilter.findObservationContext(req).ifPresent(c -> c.setPathPattern(rule.metricUri()));
                res.setStatus(429);
                res.setHeader("Retry-After", String.valueOf(r.retryAfterSeconds()));
                res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                res.setCharacterEncoding("UTF-8");
                Map<String, Object> body = new LinkedHashMap<>();
                body.put("type", "about:blank");
                body.put("title", "Quá nhiều yêu cầu");
                body.put("status", 429);
                body.put("detail", "Bạn thao tác quá nhanh, vui lòng thử lại sau " + r.retryAfterSeconds() + " giây");
                body.put("instance", path);
                res.getWriter().write(JSON.writeValueAsString(body));
                return;
            }
            break;
        }
        chain.doFilter(req, res);
    }

    /** Chỉ tin X-Forwarded-For khi kết nối đến từ proxy tin cậy; lấy IP ngoài cùng bên phải không phải proxy. */
    String clientIp(HttpServletRequest req) {
        String remote = req.getRemoteAddr();
        String xff = req.getHeader("X-Forwarded-For");
        if (xff == null || !trusted.contains(remote)) return remote;
        String[] hops = xff.split(",");
        for (int i = hops.length - 1; i >= 0; i--) {
            String ip = hops[i].trim();
            if (!ip.isEmpty() && !trusted.contains(ip)) return ip;
        }
        return remote;
    }
}
