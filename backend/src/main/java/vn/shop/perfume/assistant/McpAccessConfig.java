package vn.shop.perfume.assistant;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Khóa riêng cho /mcp: header "Authorization: Bearer MCP_API_KEY". Spring AI mở endpoint này không xác thực theo mặc định.
 * Chuỗi filter riêng, đứng trước chuỗi chung: nếu không, mọi JWT hợp lệ (kể cả của khách) đều lọt qua anyRequest().authenticated().
 * Bật MCP mà khóa trống hoặc ngắn thì ứng dụng không khởi động.
 */
@Configuration
@ConditionalOnProperty(name = "spring.ai.mcp.server.enabled", havingValue = "true")
class McpAccessConfig {
    static final int MIN_KEY_LENGTH = 32;
    private final byte[] expected;

    McpAccessConfig(@Value("${app.mcp.api-key:}") String apiKey) {
        String key = apiKey.strip();
        if (key.length() < MIN_KEY_LENGTH) {
            throw new IllegalStateException("MCP_ENABLED=true cần MCP_API_KEY dài ít nhất " + MIN_KEY_LENGTH + " ký tự ngẫu nhiên");
        }
        this.expected = ("Bearer " + key).getBytes(StandardCharsets.UTF_8);
    }

    @Bean
    @Order(1)
    SecurityFilterChain mcpChain(HttpSecurity http) throws Exception {
        return http.securityMatcher("/mcp", "/mcp/**")
                .csrf(c -> c.disable())   // không dùng cookie
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a.anyRequest().access((auth, ctx) -> new AuthorizationDecision(hasKey(ctx.getRequest()))))
                .exceptionHandling(e -> e.authenticationEntryPoint((req, res, ex) -> {
                    res.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
                    res.setStatus(401);
                }))
                .build();
    }

    private boolean hasKey(HttpServletRequest req) {
        String given = req.getHeader(HttpHeaders.AUTHORIZATION);
        return given != null && MessageDigest.isEqual(expected, given.getBytes(StandardCharsets.UTF_8));
    }
}
