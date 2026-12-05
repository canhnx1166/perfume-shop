package vn.shop.perfume.chaos;

import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Arrays;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Giả lập sự cố — CHỈ khi chạy profile "chaos" (vd. SPRING_PROFILES_ACTIVE=dev,chaos). Từ chối khởi động nếu cùng
 * lúc có profile prod. Độ trễ/lỗi được chèn trong HandlerInterceptor (sau khi Spring biết endpoint) để metric
 * http.server.requests ghi đúng uri, Grafana tách được theo từng API.
 */
@Configuration
@Profile("chaos")
class ChaosConfig implements WebMvcConfigurer {
    private static final Logger log = LoggerFactory.getLogger(ChaosConfig.class);
    private final ChaosService chaos;

    ChaosConfig(Environment env, DataSource dataSource, CircuitBreakerRegistry cbs, MeterRegistry meters) {
        if (Arrays.asList(env.getActiveProfiles()).contains("prod")) {
            throw new IllegalStateException("Không được bật profile chaos cùng prod");
        }
        this.chaos = new ChaosService(dataSource, cbs, meters);
        log.warn("""

                ************************************************************
                *  CHAOS ĐANG BẬT: /api/v1/admin/chaos/** có thể chèn lỗi,  *
                *  độ trễ, rò rỉ bộ nhớ, chiếm kết nối DB. KHÔNG dùng ở prod *
                ************************************************************""");
    }

    @Bean
    ChaosService chaosService() { return chaos; }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) throws Exception {
                String path = req.getRequestURI();
                long ms = chaos.latencyFor(path);
                if (ms > 0) Thread.sleep(ms);
                int status = chaos.errorFor(path);
                if (status > 0) {
                    throw new ResponseStatusException(HttpStatus.valueOf(status), "Lỗi giả lập (chaos)");
                }
                return true;
            }
        }).addPathPatterns("/api/**").excludePathPatterns("/api/v1/admin/chaos/**");
    }
}
