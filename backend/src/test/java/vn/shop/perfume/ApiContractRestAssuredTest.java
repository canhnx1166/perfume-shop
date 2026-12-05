package vn.shop.perfume;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;

/**
 * Hợp đồng API bằng RestAssured: mọi lỗi trả application/problem+json (RFC 9457) cùng dạng
 * {type,title,status,detail,instance}; OpenAPI (springdoc) mô tả các endpoint công khai.
 */
class ApiContractRestAssuredTest extends AbstractIntegrationTest {
    @Value("${local.server.port}") int port;

    @BeforeEach
    void setUp() {
        RestAssured.port = port;
        RestAssured.basePath = "";
    }

    @Test
    void productListIsPaged() {
        given().queryParam("size", 3)
        .when().get("/api/v1/products")
        .then().statusCode(200).contentType(ContentType.JSON)
                .body("content.size()", lessThanOrEqualTo(3))
                .body("size", equalTo(3))
                .body("totalElements", greaterThan(0))
                .body("content[0].slug", not(emptyOrNullString()));
    }

    @Test
    void notFoundIsProblemDetail() {
        given().when().get("/api/v1/products/khong-ton-tai-" + System.nanoTime())
        .then().statusCode(404)
                .contentType("application/problem+json")
                .body("status", equalTo(404))
                .body("title", not(emptyOrNullString()))
                .body("detail", not(emptyOrNullString()))
                .body("instance", startsWith("/api/v1/products/"));
    }

    @Test
    void validationErrorListsFields() {
        given().contentType(ContentType.JSON).body("{\"email\":\"khong-phai-email\",\"password\":\"1\"}")
        .when().post("/api/v1/auth/register")
        .then().statusCode(400)
                .contentType("application/problem+json")
                .body("status", equalTo(400))
                .body("errors", hasKey("email"))
                .body("errors", hasKey("password"))
                .body("instance", equalTo("/api/v1/auth/register"));
    }

    @Test
    void missingTokenIs401AndCustomerOnAdminIs403() {
        given().when().get("/api/v1/admin/products")
        .then().statusCode(401).contentType("application/problem+json").body("status", equalTo(401))
                .body("instance", equalTo("/api/v1/admin/products"));

        String token = given().contentType(ContentType.JSON)
                .body("{\"email\":\"ra" + System.nanoTime() + "@test.local\",\"password\":\"password123\",\"fullName\":\"Khách RestAssured\"}")
                .when().post("/api/v1/auth/register")
                .then().statusCode(anyOf(is(200), is(201))).extract().path("accessToken");

        given().auth().oauth2(token).when().get("/api/v1/admin/products")
        .then().statusCode(403).contentType("application/problem+json").body("status", equalTo(403))
                .body("instance", equalTo("/api/v1/admin/products"));
    }

    @Test
    void openApiDescribesPublicEndpoints() {
        given().when().get("/v3/api-docs")
        .then().statusCode(200)
                .body("openapi", startsWith("3."))
                .body("paths", hasKey("/api/v1/products"))
                .body("paths", hasKey("/api/v1/orders"))
                .body("paths", hasKey("/api/v1/payments/{code}/checkout"));
    }
}
