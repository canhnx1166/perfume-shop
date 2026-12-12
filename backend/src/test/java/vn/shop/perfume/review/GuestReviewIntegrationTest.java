package vn.shop.perfume.review;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.shop.perfume.AbstractIntegrationTest;

/**
 * Khách vãng lai (không tài khoản) đã nhận hàng đánh giá từ trang tra cứu đơn bằng mã đơn + SĐT;
 * số sao ở đầu trang sản phẩm (nằm trong cache) cập nhật ngay; admin ẩn thì sao biến mất ngay.
 */
class GuestReviewIntegrationTest extends AbstractIntegrationTest {
    @Value("${local.server.port}") int port;
    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;
    final HttpClient http = HttpClient.newHttpClient();

    record Res(int status, JsonNode body) {}

    Res call(String method, String path, Object body, Map<String, String> headers) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).header("Content-Type", "application/json");
        headers.forEach(b::header);
        b = body == null ? b.method(method, HttpRequest.BodyPublishers.noBody())
                : b.method(method, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        return new Res(r.statusCode(), r.body().isBlank() ? null : json.readTree(r.body()));
    }

    /** Tải 1 ảnh PNG nhỏ (multipart) lên /reviews/images. */
    Res upload(String query) throws Exception {
        var img = new java.awt.image.BufferedImage(40, 40, java.awt.image.BufferedImage.TYPE_INT_RGB);
        var png = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(img, "png", png);
        String boundary = "----b" + System.nanoTime();
        var body = new java.io.ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.png\"\r\n"
                + "Content-Type: image/png\r\n\r\n").getBytes());
        body.write(png.toByteArray());
        body.write(("\r\n--" + boundary + "--\r\n").getBytes());
        HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/reviews/images" + query))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(), HttpResponse.BodyHandlers.ofString());
        return new Res(r.statusCode(), r.body().isBlank() ? null : json.readTree(r.body()));
    }

    @Test
    void guestBuyerReviewsFromOrderLookupAndStarsShowImmediately() throws Exception {
        Map<String, String> admin = Map.of("Authorization", "Bearer " + call("POST", "/api/v1/auth/login",
                Map.of("email", "admin@test.local", "password", "admin-password-123"), Map.of()).body().get("accessToken").asString());
        // Sản phẩm mới, chưa có đánh giá
        String suffix = Long.toString(System.nanoTime(), 36).toUpperCase();
        long brandId = jdbc.sql("SELECT id FROM brands WHERE slug = 'dior'").query(Long.class).single();
        Res p = call("POST", "/api/v1/admin/products", Map.of("brandId", brandId, "name", "Review " + suffix, "concentration", "EDP",
                "gender", "MALE",
                "variants", List.of(Map.of("sku", "RV-" + suffix, "volumeMl", 10, "type", "DECANT", "price", 200000, "costPrice", 100000))), admin);
        assertThat(p.status()).isEqualTo(201);
        assertThat(call("POST", "/api/v1/admin/inventory/imports",
                Map.of("items", List.of(Map.of("sku", "RV-" + suffix, "qty", 5, "unitCost", 100000))), admin).status()).isEqualTo(201);
        assertThat(call("PATCH", "/api/v1/admin/products/" + p.body().get("id").asLong() + "/status",
                Map.of("status", "PUBLISHED"), admin).status()).isEqualTo(200);
        String slug = jdbc.sql("SELECT slug FROM products WHERE id = :id").param("id", p.body().get("id").asLong()).query(String.class).single();

        Res order = call("POST", "/api/v1/orders", Map.of("items", List.of(Map.of("sku", "RV-" + suffix, "qty", 1)),
                "customerName", "Lê Thị Hoa", "customerPhone", "0987000111", "paymentMethod", "COD",
                "shippingAddress", Map.of("line1", "1 Test", "province", "Hà Nội")), Map.of("Idempotency-Key", UUID.randomUUID().toString()));
        assertThat(order.status()).isEqualTo(201);
        String code = order.body().get("code").asString();

        // Trang sản phẩm đã được xem (vào cache) trước khi có đánh giá
        assertThat(call("GET", "/api/v1/products/" + slug, null, Map.of()).body().get("ratingCount").asInt()).isZero();

        Map<String, Object> review = Map.of("phone", "0987000111", "productSlug", slug, "rating", 4, "content", "Thơm, lưu hương 6 tiếng");
        assertThat(call("POST", "/api/v1/orders/" + code + "/reviews", review, Map.of()).status())
                .as("đơn chưa giao thì chưa đánh giá").isEqualTo(422);
        for (String st : List.of("CONFIRMED", "SHIPPING", "DELIVERED")) {
            assertThat(call("PATCH", "/api/v1/admin/orders/" + code + "/status", Map.of("status", st), admin).status()).isEqualTo(200);
        }

        assertThat(call("GET", "/api/v1/orders/" + code + "/reviewables?phone=0999999999", null, Map.of()).status())
                .as("sai SĐT thì không lộ đơn").isEqualTo(404);
        JsonNode items = call("GET", "/api/v1/orders/" + code + "/reviewables?phone=0987000111", null, Map.of()).body();
        assertThat(items.get(0).get("productSlug").asString()).isEqualTo(slug);
        assertThat(items.get(0).get("reviewed").asBoolean()).isFalse();

        // Ảnh đính kèm: không đăng nhập thì phải có mã đơn + SĐT đúng của đơn đã giao
        assertThat(upload("").status()).isEqualTo(401);
        assertThat(upload("?orderCode=" + code + "&phone=0999999999").status()).isEqualTo(404);
        Res img = upload("?orderCode=" + code + "&phone=0987000111");
        assertThat(img.status()).isEqualTo(201);
        String imgUrl = img.body().get("url").asString();
        assertThat(imgUrl).contains("/reviews/");
        Map<String, Object> forged = new java.util.HashMap<>(review);
        forged.put("images", List.of("https://evil.example/x.jpg"));
        assertThat(call("POST", "/api/v1/orders/" + code + "/reviews", forged, Map.of()).status())
                .as("không gắn được ảnh không do server lưu").isEqualTo(422);
        review = new java.util.HashMap<>(review);
        review.put("images", List.of(imgUrl));

        Res created = call("POST", "/api/v1/orders/" + code + "/reviews", review, Map.of());
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.body().get("images").get(0).asString()).isEqualTo(imgUrl);
        JsonNode sum = call("GET", "/api/v1/products/" + slug + "/reviews/summary", null, Map.of()).body();
        assertThat(sum.get("withMedia").asInt()).isEqualTo(1);
        assertThat(sum.get("withContent").asInt()).isEqualTo(1);
        assertThat(call("GET", "/api/v1/products/" + slug + "/reviews?withMedia=true", null, Map.of()).body()
                .get("totalElements").asInt()).isEqualTo(1);
        assertThat(created.body().get("author").asString()).isEqualTo("Lê T*** H***");
        assertThat(created.body().get("variantLabel").asString()).isEqualTo("Chiết 10ml");
        assertThat(call("POST", "/api/v1/orders/" + code + "/reviews", review, Map.of()).status()).isEqualTo(409);
        assertThat(call("GET", "/api/v1/orders/" + code + "/reviewables?phone=0987000111", null, Map.of()).body().get(0)
                .get("reviewed").asBoolean()).isTrue();

        JsonNode detail = call("GET", "/api/v1/products/" + slug, null, Map.of()).body();
        assertThat(detail.get("ratingCount").asInt()).as("cache chi tiết sản phẩm đã được xóa").isEqualTo(1);
        assertThat(detail.get("ratingAvg").asDouble()).isEqualTo(4.0);
        assertThat(call("GET", "/api/v1/products/" + slug + "/reviews", null, Map.of()).body().get("totalElements").asInt()).isEqualTo(1);

        long id = created.body().get("id").asLong();

        // Bình luận dưới đánh giá: khách chưa đăng nhập không được; có tài khoản thì được; shop trả lời có nhãn riêng
        assertThat(call("POST", "/api/v1/reviews/" + id + "/comments", Map.of("content", "Hỏi chút"), Map.of()).status()).isEqualTo(401);
        Res reg = call("POST", "/api/v1/auth/register", Map.of("email", "cm" + System.nanoTime() + "@test.local",
                "password", "password123", "fullName", "Phạm Minh Tuấn"), Map.of());
        Map<String, String> me = Map.of("Authorization", "Bearer " + reg.body().get("accessToken").asString());
        // Nút "Hữu ích": cần đăng nhập, bấm lại không tăng thêm
        assertThat(call("PUT", "/api/v1/reviews/" + id + "/like", null, Map.of()).status()).isEqualTo(401);
        assertThat(call("PUT", "/api/v1/reviews/" + id + "/like", null, me).body().get("likes").asInt()).isEqualTo(1);
        assertThat(call("PUT", "/api/v1/reviews/" + id + "/like", null, me).body().get("likes").asInt()).isEqualTo(1);
        JsonNode liked = call("GET", "/api/v1/products/" + slug + "/reviews", null, me).body().get("content").get(0);
        assertThat(liked.get("likes").asInt()).isEqualTo(1);
        assertThat(liked.get("liked").asBoolean()).isTrue();
        assertThat(call("DELETE", "/api/v1/reviews/" + id + "/like", null, me).body().get("likes").asInt()).isZero();
        assertThat(call("POST", "/api/v1/reviews/" + id + "/comments", Map.of("content", "  "), me).status()).isEqualTo(400);
        Res mine = call("POST", "/api/v1/reviews/" + id + "/comments", Map.of("content", "Bạn dùng mùa hè có gắt không?"), me);
        assertThat(mine.status()).isEqualTo(201);
        assertThat(mine.body().get("author").asString()).isEqualTo("Phạm M*** T***");
        assertThat(mine.body().get("mine").asBoolean()).isTrue();
        Res shop = call("POST", "/api/v1/reviews/" + id + "/comments", Map.of("content", "Mùa hè nên xịt 2-3 lần ạ"), admin);
        assertThat(shop.body().get("fromShop").asBoolean()).isTrue();
        assertThat(shop.body().get("author").asString()).isEqualTo("Shop phản hồi");
        JsonNode comments = call("GET", "/api/v1/products/" + slug + "/reviews", null, Map.of()).body().get("content").get(0).get("comments");
        assertThat(comments).hasSize(2);
        assertThat(comments.get(0).get("mine").asBoolean()).as("khách xem không có bình luận của mình").isFalse();
        assertThat(call("GET", "/api/v1/products/" + slug + "/reviews", null, me).body().get("content").get(0)
                .get("comments").get(0).get("mine").asBoolean()).isTrue();
        assertThat(call("DELETE", "/api/v1/reviews/comments/" + shop.body().get("id").asLong(), null, me).status())
                .as("không xóa được bình luận của người khác").isEqualTo(404);
        // Admin ẩn bình luận -> không còn hiện công khai, admin vẫn thấy
        assertThat(call("PATCH", "/api/v1/admin/review-comments/" + mine.body().get("id").asLong(), Map.of("approved", false), admin)
                .status()).isEqualTo(200);
        assertThat(call("GET", "/api/v1/products/" + slug + "/reviews", null, Map.of()).body().get("content").get(0)
                .get("comments")).hasSize(1);
        assertThat(call("GET", "/api/v1/admin/reviews", null, admin).body().get(0).get("comments")).hasSize(2);
        assertThat(call("DELETE", "/api/v1/reviews/comments/" + mine.body().get("id").asLong(), null, me).status()).isEqualTo(204);

        // Admin ẩn -> biến mất khỏi trang sản phẩm ngay
        JsonNode adminList = call("GET", "/api/v1/admin/reviews", null, admin).body();
        assertThat(adminList.get(0).get("author").asString()).isEqualTo("Lê Thị Hoa");
        assertThat(call("PATCH", "/api/v1/admin/reviews/" + id, Map.of("approved", false), admin).status()).isEqualTo(200);
        assertThat(call("GET", "/api/v1/products/" + slug, null, Map.of()).body().get("ratingCount").asInt()).isZero();
    }
}
