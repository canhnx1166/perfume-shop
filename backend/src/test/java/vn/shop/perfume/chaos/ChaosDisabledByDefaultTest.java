package vn.shop.perfume.chaos;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;

import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationContext;
import vn.shop.perfume.AbstractIntegrationTest;

/** Không có profile chaos (mặc định, dev, prod): không có bean chaos, API chaos không tồn tại. */
class ChaosDisabledByDefaultTest extends AbstractIntegrationTest {
    @Autowired ApplicationContext ctx;
    @Value("${local.server.port}") int port;

    @Test
    void noChaosBeansOrEndpoints() {
        assertThat(ctx.getBeanNamesForType(ChaosService.class)).isEmpty();
        assertThat(ctx.containsBean("chaosController")).isFalse();
        RestAssured.port = port;
        String admin = given().contentType(ContentType.JSON)
                .body("{\"email\":\"admin@test.local\",\"password\":\"admin-password-123\"}")
                .post("/api/v1/auth/login").then().statusCode(200).extract().path("accessToken");
        given().auth().oauth2(admin).get("/api/v1/admin/chaos/status").then().statusCode(404);
    }
}
