package vn.shop.perfume;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestDatabase.class)
public abstract class AbstractIntegrationTest {
    @DynamicPropertySource
    public static void db(DynamicPropertyRegistry r) {
        if (TestDatabase.externalDb()) {
            r.add("spring.datasource.url", () -> System.getenv("TEST_DB_URL"));
            r.add("spring.datasource.username", () -> System.getenv().getOrDefault("TEST_DB_USER", "shop"));
            r.add("spring.datasource.password", () -> System.getenv().getOrDefault("TEST_DB_PASSWORD", "shop"));
            r.add("spring.flyway.clean-disabled", () -> "false");
            r.add("spring.flyway.clean-on-validation-error", () -> "true");
        }
    }
}
