package vn.shop.perfume.shared;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

import io.restassured.RestAssured;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import vn.shop.perfume.AbstractIntegrationTest;
import vn.shop.perfume.TestDatabase;
import vn.shop.perfume.chaos.ChaosService;

/**
 * Pool Hikari bị chiếm hết (giả lập bằng ChaosService giữ kết nối): request cần DB phải nhận 503 + Retry-After
 * sau connection-timeout, không phải 500 sau 30 giây.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.datasource.hikari.connection-timeout=1000", "spring.datasource.hikari.maximum-pool-size=3"})
@ActiveProfiles({"test", "chaos"})
@Import(TestDatabase.class)
class DbPoolExhaustedTest {
    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) { AbstractIntegrationTest.db(r); }

    @Value("${local.server.port}") int port;
    @Autowired ChaosService chaos;

    @AfterEach
    void release() { chaos.reset(); }

    @Test
    void exhaustedPoolGives503WithRetryAfter() throws Exception {
        RestAssured.port = port;
        chaos.holdDbConnections(chaos.status().dbPoolMax(), 30);
        Thread.sleep(500); // để các luồng chaos lấy xong kết nối

        long start = System.currentTimeMillis();
        given().get("/api/v1/orders/PM-KHONG-CO?phone=0900000000")
        .then().statusCode(503)
                .header("Retry-After", "5")
                .contentType("application/problem+json")
                .body("title", equalTo("Hệ thống đang quá tải"));
        org.assertj.core.api.Assertions.assertThat(System.currentTimeMillis() - start)
                .as("lỗi nhanh theo connection-timeout, không treo lâu").isLessThan(10_000);

        chaos.reset();
        Thread.sleep(500);
        given().get("/api/v1/orders/PM-KHONG-CO?phone=0900000000").then().statusCode(404);
    }
}
