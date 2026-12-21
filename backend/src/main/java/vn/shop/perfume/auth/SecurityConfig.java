package vn.shop.perfume.auth;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
@EnableMethodSecurity
@EnableConfigurationProperties(JwtProperties.class)
class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http, MetricsAccess metricsAccess) throws Exception {
        http.csrf(c -> c.disable())   // API stateless dùng Bearer token, không dùng cookie phiên
            .cors(c -> {})
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a
                .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                // metrics: localhost, ADMIN, hoặc Prometheus trong Docker dùng Basic auth (METRICS_USER/METRICS_PASSWORD)
                .requestMatchers("/actuator/**").access(metricsAccess)
                .requestMatchers("/api/v1/auth/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/uploads/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/products/**", "/api/v1/brands", "/api/v1/categories", "/api/v1/banners",
                        "/api/v1/flash-sales/**", "/api/v1/coupons", "/api/v1/deals", "/api/v1/shop",
                        "/api/v1/notes", "/api/v1/seo/**").permitAll()
                .requestMatchers("/api/v1/cart/**").permitAll()
                // thanh toán: checkout tự kiểm SĐT/chủ đơn, callback/IPN tự kiểm chữ ký của cổng
                .requestMatchers("/api/v1/payments/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/orders", "/api/v1/orders/quote").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/orders/*", "/api/v1/orders/*/reviewables").permitAll()
                // đánh giá của khách vãng lai: service tự kiểm mã đơn + SĐT, đơn đã giao
                .requestMatchers(HttpMethod.POST, "/api/v1/orders/*/reviews").permitAll()
                // ảnh đánh giá: service tự kiểm (đã đăng nhập, hoặc mã đơn + SĐT đơn đã giao)
                .requestMatchers(HttpMethod.POST, "/api/v1/reviews/images").permitAll()
                // thống kê truy cập ẩn danh cho trang Tổng quan (giới hạn tần suất ở RateLimitFilter)
                .requestMatchers(HttpMethod.POST, "/api/v1/track").permitAll()
                // báo cáo cho n8n: controller tự kiểm header X-Webhook-Secret
                .requestMatchers(HttpMethod.GET, "/api/v1/integration/n8n/**").permitAll()
                .requestMatchers("/api/v1/admin/**").hasAnyRole("ADMIN", "STAFF")
                .anyRequest().authenticated())
            .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(jwtAuthConverter()))
                    .authenticationEntryPoint((req, res, ex) -> problem(req, res, HttpStatus.UNAUTHORIZED, "Chưa xác thực", "Token không hợp lệ hoặc đã hết hạn")))
            // 401/403 cũng trả ProblemDetail (RFC 9457) giống mọi lỗi khác của API
            .exceptionHandling(e -> e
                    .authenticationEntryPoint((req, res, ex) -> problem(req, res, HttpStatus.UNAUTHORIZED, "Chưa xác thực", "Cần đăng nhập"))
                    .accessDeniedHandler((req, res, ex) -> problem(req, res, HttpStatus.FORBIDDEN, "Không có quyền", "Tài khoản không có quyền thực hiện thao tác này")));
        return http.build();
    }

    private static final JsonMapper PROBLEM_JSON = JsonMapper.builder().build();

    private static void problem(jakarta.servlet.http.HttpServletRequest req, jakarta.servlet.http.HttpServletResponse res, HttpStatus status, String title, String detail) throws java.io.IOException {
        var pd = new java.util.LinkedHashMap<String, Object>();
        pd.put("type", "about:blank"); pd.put("title", title); pd.put("status", status.value()); pd.put("detail", detail);
        pd.put("instance", req.getRequestURI());
        res.setStatus(status.value());
        res.setCharacterEncoding("UTF-8");
        res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        res.getWriter().write(PROBLEM_JSON.writeValueAsString(pd));
    }

    private JwtAuthenticationConverter jwtAuthConverter() {
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("roles");
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter c = new JwtAuthenticationConverter();
        c.setJwtGrantedAuthoritiesConverter(roles);
        return c;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        // {bcrypt} mặc định, có thể nâng cấp sang argon2 sau mà không phá hash cũ
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    private static SecretKey key(JwtProperties p) {
        return new SecretKeySpec(p.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(JwtProperties p) { return new NimbusJwtEncoder(new ImmutableSecret<>(key(p))); }

    @Bean
    JwtDecoder jwtDecoder(JwtProperties p) {
        NimbusJwtDecoder d = NimbusJwtDecoder.withSecretKey(key(p)).macAlgorithm(MacAlgorithm.HS256).build();
        d.setJwtValidator(JwtValidators.createDefaultWithIssuer(p.issuer()));   // hạn token + đúng issuer
        return d;
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(@Value("${app.cors.allowed-origins}") List<String> origins) {
        CorsConfiguration cfg = new CorsConfiguration();
        cfg.setAllowedOrigins(origins);
        cfg.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cfg.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "X-Cart-Id"));
        cfg.setExposedHeaders(List.of("Location"));
        UrlBasedCorsConfigurationSource src = new UrlBasedCorsConfigurationSource();
        src.registerCorsConfiguration("/api/**", cfg);
        return src;
    }
}
