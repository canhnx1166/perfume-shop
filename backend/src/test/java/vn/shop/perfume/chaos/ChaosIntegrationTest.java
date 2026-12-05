package vn.shop.perfume.chaos;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;

import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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

/** Profile chaos: chèn lỗi/độ trễ theo URI qua API admin, metric ghi đúng endpoint, reset tắt hết. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles({"test", "chaos"})
@Import(TestDatabase.class)
class ChaosIntegrationTest {
    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) { AbstractIntegrationTest.db(r); }

    @Value("${local.server.port}") int port;
    @Autowired ChaosService chaos;
    @Autowired org.springframework.jdbc.core.simple.JdbcClient jdbc;
    String admin;

    @BeforeEach
    void setUp() {
        RestAssured.port = port;
        admin = given().contentType(ContentType.JSON)
                .body("{\"email\":\"admin@test.local\",\"password\":\"admin-password-123\"}")
                .post("/api/v1/auth/login").then().statusCode(200).extract().path("accessToken");
    }

    @AfterEach
    void reset() { chaos.reset(); }

    @Test
    void injectsErrorsAndLatencyOnlyWhereConfigured() {
        given().auth().oauth2(admin).contentType(ContentType.JSON)
                .body("{\"patterns\":[\"/api/v1/brands\"],\"percent\":100,\"status\":503}")
                .put("/api/v1/admin/chaos/error")
        .then().statusCode(200).body("error.status", equalTo(503));

        given().get("/api/v1/brands")
        .then().statusCode(503).contentType("application/problem+json").body("detail", containsString("chaos"));
        given().get("/api/v1/categories").then().statusCode(200);

        given().auth().oauth2(admin).contentType(ContentType.JSON)
                .body("{\"patterns\":[\"/api/v1/categories\"],\"minMs\":300,\"maxMs\":300}")
                .put("/api/v1/admin/chaos/latency").then().statusCode(200);
        long ms = given().get("/api/v1/categories").then().statusCode(200).extract().time();
        assertThat(ms).isGreaterThanOrEqualTo(300);

        // metric gắn đúng uri để Grafana tách theo API
        given().auth().oauth2(admin).get("/actuator/prometheus")
        .then().statusCode(200)
                .body(containsString("uri=\"/api/v1/brands\""))
                .body(containsString("status=\"503\""))
                .body(containsString("chaos_active{"));

        given().auth().oauth2(admin).post("/api/v1/admin/chaos/reset")
        .then().statusCode(200).body("error", nullValue()).body("latency", nullValue());
        given().get("/api/v1/brands").then().statusCode(200);
    }

    @Test
    void cleanupRemovesOnlyLoadtestOrdersAndReturnsStock() {
        String sku = jdbc.sql("SELECT v.sku FROM product_variants v JOIN products p ON p.id = v.product_id WHERE v.active AND p.status = 'PUBLISHED' AND v.stock_qty - v.reserved_qty >= 2 ORDER BY v.id LIMIT 1")
                .query(String.class).single();
        int reservedBefore = reserved(sku);
        String loadtest = placeOrder(sku, "LOADTEST k6", "LOADTEST");
        String real = placeOrder(sku, "Khách thật", "Giao giờ hành chính");
        assertThat(reserved(sku)).isEqualTo(reservedBefore + 2);

        given().auth().oauth2(admin).post("/api/v1/admin/chaos/cleanup-loadtest")
        .then().statusCode(200).body("cancelled", greaterThanOrEqualTo(1)).body("deleted", greaterThanOrEqualTo(1));

        assertThat(count(loadtest)).as("đơn LOADTEST bị xóa").isZero();
        assertThat(count(real)).as("đơn thật giữ nguyên").isEqualTo(1);
        assertThat(reserved(sku)).as("kho giữ cho đơn LOADTEST được trả").isEqualTo(reservedBefore + 1);
        // dọn đơn thật của test
        given().auth().oauth2(admin).contentType(ContentType.JSON).body("{\"status\":\"CANCELLED\",\"note\":\"test\"}")
                .patch("/api/v1/admin/orders/" + real + "/status");
    }

    String placeOrder(String sku, String name, String note) {
        String body = """
                {"items":[{"sku":"%s","qty":1}],"customerName":"%s","customerPhone":"0900000001",
                 "shippingAddress":{"line1":"1 Test","province":"Hà Nội"},"note":"%s","paymentMethod":"COD"}"""
                .formatted(sku, name, note);
        return given().contentType(ContentType.JSON).header("Idempotency-Key", java.util.UUID.randomUUID().toString())
                .body(body).post("/api/v1/orders").then().statusCode(201).extract().path("code");
    }

    int reserved(String sku) {
        return jdbc.sql("SELECT reserved_qty FROM product_variants WHERE sku = :s").param("s", sku).query(Integer.class).single();
    }

    long count(String code) {
        return jdbc.sql("SELECT count(*) FROM orders WHERE code = :c").param("c", code).query(Long.class).single();
    }

    @Test
    void chaosApiNeedsAdmin() {
        given().get("/api/v1/admin/chaos/status").then().statusCode(401);
    }
}
