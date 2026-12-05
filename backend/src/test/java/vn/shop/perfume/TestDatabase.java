package vn.shop.perfume;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Mặc định dùng Testcontainers (PostgreSQL 17, cần Docker).
 * Nếu đặt biến môi trường TEST_DB_URL thì dùng DB có sẵn (CI không có Docker), xem AbstractIntegrationTest.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestDatabase {
    static boolean externalDb() { return System.getenv("TEST_DB_URL") != null; }

    @Bean
    @ServiceConnection
    @Conditional(NoExternalDb.class)
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer("postgres:17-alpine");
    }

    static class NoExternalDb implements org.springframework.context.annotation.Condition {
        @Override
        public boolean matches(ConditionContext ctx, AnnotatedTypeMetadata md) { return !externalDb(); }
    }
}
