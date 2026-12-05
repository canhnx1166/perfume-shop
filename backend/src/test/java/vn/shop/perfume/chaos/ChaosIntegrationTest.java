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
    void paymentBurstOpensCircuitBreaker() throws Exception {
        given().auth().oauth2(admin).contentType(ContentType.JSON)
                .body("{\"failurePercent\":100,\"timeoutPercent\":0,\"timeoutMs\":0,\"calls\":8,\"intervalMs\":20}")
                .post("/api/v1/admin/chaos/payment").then().statusCode(200);
        for (int i = 0; i < 100 && !"OPEN".equals(chaos.status().paymentCircuit()); i++) Thread.sleep(50);
        assertThat(chaos.status().paymentCircuit()).isEqualTo("OPEN");
    }

    @Test
    void chaosApiNeedsAdmin() {
        given().get("/api/v1/admin/chaos/status").then().statusCode(401);
    }
}
