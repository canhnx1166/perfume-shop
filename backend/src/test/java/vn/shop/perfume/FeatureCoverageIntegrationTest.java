package vn.shop.perfume;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Bổ sung các kịch bản API chưa có trong ShopApiIntegrationTest / GuestReviewIntegrationTest / OnlinePaymentsIntegrationTest:
 * đăng nhập/đăng xuất, hồ sơ & mật khẩu, sổ địa chỉ, yêu thích, giỏ hàng (sửa/xóa), thương hiệu/nốt hương/biến thể,
 * trạng thái sản phẩm với khách, banner, sửa mã giảm giá, bật/tắt flash sale, phân quyền STAFF, báo cáo, SEO, lượt thích đánh giá.
 */
class FeatureCoverageIntegrationTest extends AbstractIntegrationTest {
    @Value("${local.server.port}") int port;
    @Autowired JsonMapper json;
    @Autowired JdbcClient jdbc;

    final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
    String adminToken;

    record Res(int status, JsonNode body, String raw, java.net.http.HttpHeaders headers) {}

    Res call(String method, String path, Object body, Map<String, String> headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        headers.forEach(b::header);
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        String raw = r.body();
        JsonNode node = null;
        if (raw != null && !raw.isBlank() && (raw.startsWith("{") || raw.startsWith("["))) node = json.readTree(raw);
        return new Res(r.statusCode(), node, raw, r.headers());
    }

    Res get(String path) throws Exception { return call("GET", path, null, Map.of()); }

    Map<String, String> admin() { return bearer(adminToken); }

    static Map<String, String> bearer(String token) { return Map.of("Authorization", "Bearer " + token); }

    @BeforeEach
    void login() throws Exception {
        Res r = call("POST", "/api/v1/auth/login", Map.of("email", "admin@test.local", "password", "admin-password-123"), Map.of());
        assertThat(r.status()).isEqualTo(200);
        adminToken = r.body().get("accessToken").asString();
    }

    // ================= Tài khoản =================

    @Test
    @DisplayName("Đăng ký trùng email, đăng nhập sai mật khẩu, đăng xuất thu hồi refresh token")
    void authNegativeCasesAndLogout() throws Exception {
        String email = "auth" + System.nanoTime() + "@test.local";
        Map<String, Object> reg = Map.of("email", email, "password", "password123", "fullName", "Lê Văn Khách");
        Res r = call("POST", "/api/v1/auth/register", reg, Map.of());
        assertThat(r.status()).isEqualTo(201);
        assertThat(call("POST", "/api/v1/auth/register", reg, Map.of()).status()).isEqualTo(409);

        // validate: email sai, mật khẩu ngắn, SĐT sai
        assertThat(call("POST", "/api/v1/auth/register", Map.of("email", "khong-phai-email", "password", "123", "fullName", "X"), Map.of()).status())
                .isEqualTo(400);
        assertThat(call("POST", "/api/v1/auth/register", Map.of("email", "p" + email, "password", "password123", "fullName", "X",
                "phone", "12345"), Map.of()).status()).isEqualTo(400);

        assertThat(call("POST", "/api/v1/auth/login", Map.of("email", email, "password", "sai-mat-khau"), Map.of()).status()).isEqualTo(401);
        // email không phân biệt hoa thường
        assertThat(call("POST", "/api/v1/auth/login", Map.of("email", email.toUpperCase(), "password", "password123"), Map.of()).status())
                .isEqualTo(200);

        String refresh = r.body().get("refreshToken").asString();
        assertThat(call("POST", "/api/v1/auth/logout", Map.of("refreshToken", refresh), Map.of()).status()).isEqualTo(204);
        assertThat(call("POST", "/api/v1/auth/refresh", Map.of("refreshToken", refresh), Map.of()).status()).isEqualTo(401);
        assertThat(call("GET", "/api/v1/me", null, bearer("token-gia")).status()).isEqualTo(401);
    }

    @Test
    @DisplayName("Hồ sơ, đổi mật khẩu, sổ địa chỉ (sửa/xóa/mặc định), yêu thích (slugs/xóa)")
    void profilePasswordAddressesAndWishlist() throws Exception {
        String email = "me" + System.nanoTime() + "@test.local";
        Res reg = call("POST", "/api/v1/auth/register", Map.of("email", email, "password", "password123", "fullName", "Phạm Thu"), Map.of());
        Map<String, String> me = bearer(reg.body().get("accessToken").asString());

        Res profile = call("GET", "/api/v1/me", null, me);
        assertThat(profile.body().get("email").asString()).isEqualTo(email);
        assertThat(profile.body().get("role").asString()).isEqualTo("CUSTOMER");

        Res upd = call("PUT", "/api/v1/me", Map.of("fullName", "Phạm Thu Hà", "phone", "0901234567", "marketingConsent", true), me);
        assertThat(upd.status()).isEqualTo(200);
        assertThat(upd.body().get("fullName").asString()).isEqualTo("Phạm Thu Hà");
        assertThat(upd.body().get("phone").asString()).isEqualTo("0901234567");
        assertThat(upd.body().get("marketingConsent").asBoolean()).isTrue();
        assertThat(call("PUT", "/api/v1/me", Map.of("fullName", "X", "phone", "abc"), me).status()).isEqualTo(400);

        // đổi mật khẩu: sai mật khẩu cũ -> 422, đúng -> 204, đăng nhập bằng mật khẩu mới
        assertThat(call("POST", "/api/v1/me/password", Map.of("currentPassword", "sai-roi-123", "newPassword", "newpass456"), me).status())
                .isEqualTo(422);
        assertThat(call("POST", "/api/v1/me/password", Map.of("currentPassword", "password123", "newPassword", "newpass456"), me).status())
                .isEqualTo(204);
        assertThat(call("POST", "/api/v1/auth/login", Map.of("email", email, "password", "password123"), Map.of()).status()).isEqualTo(401);
        assertThat(call("POST", "/api/v1/auth/login", Map.of("email", email, "password", "newpass456"), Map.of()).status()).isEqualTo(200);

        // địa chỉ
        Res a1 = call("POST", "/api/v1/me/addresses", Map.of("recipient", "Hà", "phone", "0901234567", "line1", "5 Trần Phú", "province", "Đà Nẵng"), me);
        assertThat(a1.status()).isEqualTo(201);
        long firstId = a1.body().get(0).get("id").asLong();
        Res a2 = call("POST", "/api/v1/me/addresses", Map.of("recipient", "Hà (cơ quan)", "phone", "0901234567", "line1", "9 Bạch Đằng",
                "province", "Đà Nẵng", "isDefault", true), me);
        assertThat(a2.body().size()).isEqualTo(2);
        long secondId = -1;
        int defaults = 0;
        for (JsonNode a : a2.body()) {
            if (a.get("isDefault").asBoolean()) { defaults++; secondId = a.get("id").asLong(); }
        }
        assertThat(defaults).as("chỉ một địa chỉ mặc định").isEqualTo(1);
        assertThat(secondId).isNotEqualTo(firstId);

        Res edited = call("PUT", "/api/v1/me/addresses/" + firstId, Map.of("recipient", "Hà", "phone", "0901234567",
                "line1", "7 Trần Phú", "province", "Đà Nẵng"), me);
        assertThat(edited.status()).isEqualTo(200);
        boolean found = false;
        for (JsonNode a : edited.body()) found |= a.get("line1").asString().equals("7 Trần Phú");
        assertThat(found).isTrue();
        assertThat(call("DELETE", "/api/v1/me/addresses/" + secondId, null, me).body().size()).isEqualTo(1);
        // xóa địa chỉ mặc định -> địa chỉ còn lại tự thành mặc định
        assertThat(call("GET", "/api/v1/me/addresses", null, me).body().get(0).get("isDefault").asBoolean()).isTrue();

        // người khác không sửa/xóa được địa chỉ của mình (xóa là idempotent, chỉ trong phạm vi chủ tài khoản)
        Map<String, String> other = bearer(call("POST", "/api/v1/auth/register", Map.of("email", "o" + email, "password", "password123",
                "fullName", "Người khác"), Map.of()).body().get("accessToken").asString());
        assertThat(call("PUT", "/api/v1/me/addresses/" + firstId, Map.of("recipient", "Hacker", "phone", "0901234567",
                "line1", "x", "province", "y"), other).status()).isEqualTo(404);
        call("DELETE", "/api/v1/me/addresses/" + firstId, null, other);
        assertThat(call("GET", "/api/v1/me/addresses", null, me).body().size()).as("địa chỉ vẫn còn").isEqualTo(1);

        // yêu thích
        assertThat(call("PUT", "/api/v1/me/wishlist/dior-sauvage-edp", null, me).status()).isEqualTo(204);
        assertThat(call("PUT", "/api/v1/me/wishlist/dior-sauvage-edp", null, me).status()).as("thêm lại không lỗi").isEqualTo(204);
        assertThat(call("GET", "/api/v1/me/wishlist/slugs", null, me).body().toString()).contains("dior-sauvage-edp");
        assertThat(call("PUT", "/api/v1/me/wishlist/khong-ton-tai-xyz", null, me).status()).isEqualTo(404);
        assertThat(call("DELETE", "/api/v1/me/wishlist/dior-sauvage-edp", null, me).status()).isEqualTo(204);
        assertThat(call("GET", "/api/v1/me/wishlist", null, me).body().size()).isZero();
    }

    // ================= Giỏ hàng & đơn của tôi =================

    @Test
    @DisplayName("Giỏ hàng: thêm, cộng dồn, sửa số lượng, xóa, validate số lượng; đếm đơn của tôi")
    void cartEditRemoveAndMyOrderCounts() throws Exception {
        String sku = createProductWithStock(5);
        String cartId = call("POST", "/api/v1/cart", null, Map.of()).body().get("cartId").asString();
        call("POST", "/api/v1/cart/" + cartId + "/items", Map.of("sku", sku, "qty", 1), Map.of());
        Res twice = call("POST", "/api/v1/cart/" + cartId + "/items", Map.of("sku", sku, "qty", 2), Map.of());
        assertThat(twice.body().get("totalQty").asInt()).as("cộng dồn cùng SKU").isEqualTo(3);
        assertThat(twice.body().get("items").size()).isEqualTo(1);

        Res set = call("PATCH", "/api/v1/cart/" + cartId + "/items/" + sku, Map.of("qty", 4), Map.of());
        assertThat(set.status()).isEqualTo(200);
        assertThat(set.body().get("totalQty").asInt()).isEqualTo(4);
        assertThat(set.body().get("subtotal").asLong()).isEqualTo(4 * 500000);
        assertThat(call("PATCH", "/api/v1/cart/" + cartId + "/items/" + sku, Map.of("qty", 0), Map.of()).status()).isEqualTo(400);
        assertThat(call("PATCH", "/api/v1/cart/" + cartId + "/items/" + sku, Map.of("qty", 11), Map.of()).status()).isEqualTo(400);

        Res removed = call("DELETE", "/api/v1/cart/" + cartId + "/items/" + sku, null, Map.of());
        assertThat(removed.body().get("totalQty").asInt()).isZero();
        assertThat(call("GET", "/api/v1/cart/" + cartId, null, Map.of()).body().get("items").size()).isZero();
        assertThat(call("GET", "/api/v1/cart/khong-phai-uuid", null, Map.of()).status()).isEqualTo(400);

        // đơn của tôi: đếm theo trạng thái
        Res reg = call("POST", "/api/v1/auth/register", Map.of("email", "cnt" + System.nanoTime() + "@test.local",
                "password", "password123", "fullName", "Khách Đếm"), Map.of());
        Map<String, String> me = new HashMap<>(bearer(reg.body().get("accessToken").asString()));
        me.put("Idempotency-Key", UUID.randomUUID().toString());
        assertThat(call("POST", "/api/v1/orders", orderBody(sku), me).status()).isEqualTo(201);
        me.remove("Idempotency-Key");
        Res counts = call("GET", "/api/v1/me/orders/counts", null, me);
        assertThat(counts.status()).isEqualTo(200);
        assertThat(counts.body().get("NEW").asLong()).isEqualTo(1);
        assertThat(call("GET", "/api/v1/me/orders/counts", null, Map.of()).status()).isEqualTo(401);

        // admin xem chi tiết đơn
        String code = call("GET", "/api/v1/me/orders", null, me).body().get("content").get(0).get("code").asString();
        Res detail = call("GET", "/api/v1/admin/orders/" + code, null, admin());
        assertThat(detail.status()).isEqualTo(200);
        assertThat(detail.body().get("items").get(0).get("sku").asString()).isEqualTo(sku);
        assertThat(call("GET", "/api/v1/admin/orders/KHONG-CO", null, admin()).status()).isEqualTo(404);
    }

    @Test
    @DisplayName("Đặt đơn: thiếu thông tin -> 400, hết hàng -> 409, SKU không tồn tại")
    void placeOrderValidation() throws Exception {
        Map<String, Object> bad = orderBody("DIOR-SAUVAGE-EDP-10");
        bad.put("customerPhone", "123");
        assertThat(call("POST", "/api/v1/orders", bad, Map.of("Idempotency-Key", UUID.randomUUID().toString())).status()).isEqualTo(400);

        Map<String, Object> noName = orderBody("DIOR-SAUVAGE-EDP-10");
        noName.remove("customerName");
        assertThat(call("POST", "/api/v1/orders", noName, Map.of("Idempotency-Key", UUID.randomUUID().toString())).status()).isEqualTo(400);

        String sku = createProductWithStock(1);
        Map<String, Object> tooMany = orderBody(null);
        tooMany.put("items", List.of(Map.of("sku", sku, "qty", 2)));
        assertThat(call("POST", "/api/v1/orders", tooMany, Map.of("Idempotency-Key", UUID.randomUUID().toString())).status()).isEqualTo(409);

        Res unknown = call("POST", "/api/v1/orders", orderBody("KHONG-CO-SKU"), Map.of("Idempotency-Key", UUID.randomUUID().toString()));
        assertThat(unknown.status()).isBetween(400, 422);
    }

    // ================= Danh mục sản phẩm (admin) =================

    @Test
    @DisplayName("Thương hiệu CRUD, nốt hương, biến thể (thêm/sửa/ngừng bán), sản phẩm nháp/lưu trữ bị ẩn với khách")
    void brandsNotesVariantsAndProductVisibility() throws Exception {
        String suffix = Long.toString(System.nanoTime(), 36).toUpperCase();

        // thương hiệu
        Res b = call("POST", "/api/v1/admin/brands", Map.of("name", "Hãng " + suffix, "country", "Pháp"), admin());
        assertThat(b.status()).isEqualTo(201);
        long brandId = b.body().get("id").asLong();
        String brandSlug = b.body().get("slug").asString();
        assertThat(brandSlug).doesNotContain(" ").isLowerCase();
        Res bu = call("PUT", "/api/v1/admin/brands/" + brandId, Map.of("name", "Hãng " + suffix, "country", "Ý"), admin());
        assertThat(bu.body().get("country").asString()).isEqualTo("Ý");
        assertThat(get("/api/v1/brands").body().toString()).contains(brandSlug);

        // nốt hương mới xuất hiện ở danh sách công khai
        Res note = call("POST", "/api/v1/admin/notes", Map.of("name", "Nốt " + suffix), admin());
        assertThat(note.status()).isEqualTo(201);
        assertThat(get("/api/v1/notes").body().toString()).contains(note.body().get("slug").asString());
        assertThat(get("/api/v1/categories").status()).isEqualTo(200);

        // sản phẩm nháp: khách không thấy; không biến thể thì không xuất bản được
        Res p = call("POST", "/api/v1/admin/products", Map.of("brandId", brandId, "name", "SP " + suffix,
                "concentration", "EDP", "gender", "FEMALE",
                "notes", List.of(Map.of("noteId", note.body().get("id").asLong(), "layer", "TOP"))), admin());
        assertThat(p.status()).isEqualTo(201);
        long pid = p.body().get("id").asLong();
        String slug = p.body().get("slug").asString();
        assertThat(p.body().get("status").asString()).isEqualTo("DRAFT");
        assertThat(get("/api/v1/products/" + slug).status()).isEqualTo(404);
        assertThat(call("PATCH", "/api/v1/admin/products/" + pid + "/status", Map.of("status", "PUBLISHED"), admin()).status()).isEqualTo(422);

        // thêm biến thể -> xuất bản -> khách thấy, lọc theo thương hiệu & nốt
        Res v = call("POST", "/api/v1/admin/products/" + pid + "/variants", Map.of("sku", "VAR-" + suffix, "volumeMl", 100,
                "type", "FULL", "price", 2_000_000, "costPrice", 1_000_000), admin());
        assertThat(v.status()).isEqualTo(201);
        long vid = v.body().get("id").asLong();
        Res v2 = call("POST", "/api/v1/admin/products/" + pid + "/variants", Map.of("sku", "VAR2-" + suffix, "volumeMl", 10,
                "type", "DECANT", "price", 300_000), admin());
        assertThat(v2.status()).isEqualTo(201);
        assertThat(call("POST", "/api/v1/admin/products/" + pid + "/variants", Map.of("sku", "co dau cach", "volumeMl", 10,
                "type", "DECANT", "price", 1), admin()).status()).isEqualTo(400);

        assertThat(call("PATCH", "/api/v1/admin/products/" + pid + "/status", Map.of("status", "PUBLISHED"), admin()).status()).isEqualTo(200);
        Res pub = get("/api/v1/products/" + slug);
        assertThat(pub.status()).isEqualTo(200);
        assertThat(pub.body().get("variants").size()).isEqualTo(2);
        assertThat(get("/api/v1/products?brand=" + brandSlug).body().get("totalElements").asLong()).isEqualTo(1);
        assertThat(get("/api/v1/products?note=" + note.body().get("slug").asString()).body().get("totalElements").asLong()).isEqualTo(1);

        // sửa giá biến thể -> giá mới hiển thị; ngừng bán 1 biến thể -> khách chỉ thấy 1
        Res vu = call("PUT", "/api/v1/admin/variants/" + vid, Map.of("sku", "VAR-" + suffix, "volumeMl", 100, "type", "FULL",
                "price", 1_800_000, "compareAtPrice", 2_000_000, "costPrice", 1_000_000), admin());
        assertThat(vu.status()).isEqualTo(200);
        assertThat(vu.body().get("price").asLong()).isEqualTo(1_800_000);
        assertThat(call("DELETE", "/api/v1/admin/variants/" + v2.body().get("id").asLong(), null, admin()).status()).isEqualTo(204);
        Res after = get("/api/v1/products/" + slug);
        assertThat(after.body().get("variants").size()).isEqualTo(1);
        assertThat(after.body().get("variants").get(0).get("price").asLong()).isEqualTo(1_800_000);

        // thương hiệu có sản phẩm -> không xóa được
        assertThat(call("DELETE", "/api/v1/admin/brands/" + brandId, null, admin()).status()).isEqualTo(409);

        // lưu trữ -> khách không thấy nữa, không còn trong sitemap
        assertThat(call("PATCH", "/api/v1/admin/products/" + pid + "/status", Map.of("status", "ARCHIVED"), admin()).status()).isEqualTo(200);
        assertThat(get("/api/v1/products/" + slug).status()).isEqualTo(404);
        assertThat(get("/api/v1/seo/sitemap.xml").raw()).doesNotContain(slug);

        // thương hiệu trống -> xóa được
        Res empty = call("POST", "/api/v1/admin/brands", Map.of("name", "Trống " + suffix), admin());
        assertThat(call("DELETE", "/api/v1/admin/brands/" + empty.body().get("id").asLong(), null, admin()).status()).isEqualTo(204);
    }

    // ================= Nội dung & khuyến mãi =================

    @Test
    @DisplayName("Banner: tạo, sửa, ẩn khỏi trang chủ, xóa")
    void bannerCrud() throws Exception {
        String title = "Banner " + System.nanoTime();
        assertThat(call("POST", "/api/v1/admin/banners", Map.of("title", title, "linkUrl", "/nuoc-hoa", "bgColor", "#C4167F",
                "sortOrder", 99, "active", true), admin()).status()).isEqualTo(201);
        assertThat(call("POST", "/api/v1/admin/banners", Map.of("title", "x", "bgColor", "red"), admin()).status()).isEqualTo(400);
        assertThat(get("/api/v1/banners").body().toString()).contains(title);

        long id = -1;
        for (JsonNode n : call("GET", "/api/v1/admin/banners", null, admin()).body()) {
            if (n.get("title").asString().equals(title)) id = n.get("id").asLong();
        }
        assertThat(id).isPositive();
        assertThat(call("PUT", "/api/v1/admin/banners/" + id, Map.of("title", title, "active", false), admin()).status()).isEqualTo(200);
        assertThat(get("/api/v1/banners").body().toString()).doesNotContain(title);
        assertThat(call("GET", "/api/v1/admin/banners", null, admin()).body().toString()).contains(title);

        assertThat(call("DELETE", "/api/v1/admin/banners/" + id, null, admin()).status()).isEqualTo(204);
        assertThat(call("GET", "/api/v1/admin/banners", null, admin()).body().toString()).doesNotContain(title);
        assertThat(call("PUT", "/api/v1/admin/banners/" + id, Map.of("title", title), admin()).status()).isEqualTo(404);
        assertThat(call("POST", "/api/v1/admin/banners", Map.of("title", "x"), Map.of()).status()).isEqualTo(401);
    }

    @Test
    @DisplayName("Mã giảm giá: tạo, áp dụng, tắt thì báo lỗi; flash sale: tắt/bật")
    void couponUpdateAndFlashSaleToggle() throws Exception {
        String code = "QA" + Long.toString(System.nanoTime(), 36).toUpperCase();
        Map<String, Object> coupon = new HashMap<>(Map.of("code", code, "type", "PERCENT", "value", 10, "maxDiscount", 50_000,
                "description", "Giảm 10%", "active", true));
        assertThat(call("POST", "/api/v1/admin/coupons", coupon, admin()).status()).isEqualTo(201);
        assertThat(call("POST", "/api/v1/admin/coupons", coupon, admin()).status()).as("trùng mã").isEqualTo(409);

        Map<String, Object> quoteBody = Map.of("items", List.of(Map.of("sku", "LELABO-SANTAL33-EDP-10", "qty", 2)), "couponCode", code);
        Res q = call("POST", "/api/v1/orders/quote", quoteBody, Map.of());
        assertThat(q.body().get("discount").asLong()).isPositive().isLessThanOrEqualTo(50_000);

        long id = -1;
        for (JsonNode n : call("GET", "/api/v1/admin/coupons", null, admin()).body()) {
            if (n.get("code").asString().equalsIgnoreCase(code)) id = n.get("id").asLong();
        }
        coupon.put("active", false);
        assertThat(call("PUT", "/api/v1/admin/coupons/" + id, coupon, admin()).status()).isEqualTo(200);
        Res q2 = call("POST", "/api/v1/orders/quote", quoteBody, Map.of());
        assertThat(q2.body().get("discount").asLong()).isZero();
        assertThat(q2.body().get("couponError").asString()).isNotBlank();

        // flash sale tương lai: xuất hiện ở "sắp diễn ra", tắt thì biến mất
        Res fs = call("POST", "/api/v1/admin/flash-sales", Map.of("name", "QA " + code, "startsAt", "2031-01-01T00:00:00Z",
                "endsAt", "2031-01-02T00:00:00Z", "items", List.of(Map.of("sku", "LELABO-SANTAL33-EDP-10", "salePrice", 400000, "quota", 2))), admin());
        assertThat(fs.status()).isEqualTo(201);
        long fsId = fs.body().get("id").asLong();
        assertThat(get("/api/v1/flash-sales/upcoming").raw()).contains("QA " + code);
        assertThat(call("PATCH", "/api/v1/admin/flash-sales/" + fsId, Map.of("active", false), admin()).status()).isEqualTo(200);
        assertThat(get("/api/v1/flash-sales/upcoming").raw()).doesNotContain("QA " + code);
        // kết thúc trước khi bắt đầu -> lỗi
        assertThat(call("POST", "/api/v1/admin/flash-sales", Map.of("name", "Sai", "startsAt", "2031-01-02T00:00:00Z",
                "endsAt", "2031-01-01T00:00:00Z", "items", List.of(Map.of("sku", "LELABO-SANTAL33-EDP-10", "salePrice", 1, "quota", 1))), admin())
                .status()).isBetween(400, 422);
    }

    // ================= Phân quyền =================

    @Test
    @DisplayName("STAFF xem và xử lý đơn được, nhưng không tạo mã giảm giá / không xóa sản phẩm")
    void staffRolePermissions() throws Exception {
        String email = "staff" + System.nanoTime() + "@test.local";
        call("POST", "/api/v1/auth/register", Map.of("email", email, "password", "password123", "fullName", "Nhân viên"), Map.of());
        jdbc.sql("UPDATE users SET role = 'STAFF' WHERE email = :e").param("e", email).update();
        Map<String, String> staff = bearer(call("POST", "/api/v1/auth/login", Map.of("email", email, "password", "password123"), Map.of())
                .body().get("accessToken").asString());

        assertThat(call("GET", "/api/v1/admin/orders", null, staff).status()).isEqualTo(200);
        assertThat(call("GET", "/api/v1/admin/coupons", null, staff).status()).isEqualTo(200);
        assertThat(call("GET", "/api/v1/admin/banners", null, staff).status()).isEqualTo(200);
        assertThat(call("POST", "/api/v1/admin/coupons", Map.of("code", "STAFFX", "type", "FIXED", "value", 1), staff).status()).isEqualTo(403);
        assertThat(call("POST", "/api/v1/admin/flash-sales", Map.of("name", "x", "startsAt", "2031-01-01T00:00:00Z",
                "endsAt", "2031-01-02T00:00:00Z", "items", List.of(Map.of("sku", "LELABO-SANTAL33-EDP-10", "salePrice", 1, "quota", 1))), staff)
                .status()).isEqualTo(403);
        assertThat(call("DELETE", "/api/v1/admin/products/1", null, staff).status()).isEqualTo(403);
        assertThat(call("DELETE", "/api/v1/admin/brands/1", null, staff).status()).isEqualTo(403);

        String sku = createProductWithStock(1);
        Res o = call("POST", "/api/v1/orders", orderBody(sku), Map.of("Idempotency-Key", UUID.randomUUID().toString()));
        assertThat(call("PATCH", "/api/v1/admin/orders/" + o.body().get("code").asString() + "/status", Map.of("status", "CONFIRMED"), staff)
                .status()).isEqualTo(200);
    }

    // ================= Báo cáo, tồn kho, SEO =================

    @Test
    @DisplayName("Báo cáo doanh thu theo khoảng, hàng sắp hết, sitemap/robots")
    void reportsLowStockAndSeo() throws Exception {
        String sku = createProductWithStock(1); // ngưỡng mặc định > 1 -> vào danh sách sắp hết
        Res low = call("GET", "/api/v1/admin/inventory/low-stock", null, admin());
        assertThat(low.status()).isEqualTo(200);
        assertThat(low.raw()).contains(sku);
        assertThat(call("GET", "/api/v1/admin/reports/low-stock?threshold=5", null, admin()).raw()).contains(sku);

        LocalDate today = LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        Res rev = call("GET", "/api/v1/admin/reports/revenue?from=" + today.minusDays(6) + "&to=" + today, null, admin());
        assertThat(rev.status()).isEqualTo(200);
        assertThat(rev.body().size()).isEqualTo(7);
        assertThat(call("GET", "/api/v1/admin/reports/revenue", null, admin()).status()).isEqualTo(400);
        assertThat(call("GET", "/api/v1/admin/reports/daily?days=30", null, admin()).body().size()).isEqualTo(30);

        Res sitemap = get("/api/v1/seo/sitemap.xml");
        assertThat(sitemap.status()).isEqualTo(200);
        assertThat(sitemap.raw()).startsWith("<?xml").contains("<urlset").contains("dior-sauvage-edp");
        Res robots = get("/api/v1/seo/robots.txt");
        assertThat(robots.raw()).contains("Disallow: /admin").contains("Sitemap: ");
        assertThat(get("/api/v1/seo/sitemap-data").status()).isEqualTo(200);
    }

    // ================= Đánh giá =================

    @Test
    @DisplayName("Lượt thích đánh giá: cần đăng nhập, bấm 2 lần chỉ tính 1, bỏ thích; tóm tắt sao")
    void reviewLikesAndSummary() throws Exception {
        String sku = createProductWithStock(2);
        String slug = jdbc.sql("SELECT p.slug FROM products p JOIN product_variants v ON v.product_id = p.id WHERE v.sku = :s")
                .param("s", sku).query(String.class).single();
        Res reg = call("POST", "/api/v1/auth/register", Map.of("email", "rv" + System.nanoTime() + "@test.local",
                "password", "password123", "fullName", "Người Mua"), Map.of());
        Map<String, String> buyer = bearer(reg.body().get("accessToken").asString());
        Map<String, String> h = new HashMap<>(buyer);
        h.put("Idempotency-Key", UUID.randomUUID().toString());
        String code = call("POST", "/api/v1/orders", orderBody(sku), h).body().get("code").asString();
        for (String st : List.of("CONFIRMED", "SHIPPING", "DELIVERED")) {
            call("PATCH", "/api/v1/admin/orders/" + code + "/status", Map.of("status", st), admin());
        }
        assertThat(call("GET", "/api/v1/me/reviewables", null, buyer).raw()).contains(slug);
        assertThat(call("POST", "/api/v1/products/" + slug + "/reviews", Map.of("rating", 6), buyer).status()).isEqualTo(400);
        long reviewId = call("POST", "/api/v1/products/" + slug + "/reviews", Map.of("rating", 4, "content", "Ổn"), buyer)
                .body().get("id").asLong();

        Res sum = get("/api/v1/products/" + slug + "/reviews/summary");
        assertThat(sum.status()).isEqualTo(200);
        assertThat(sum.raw()).contains("4");

        assertThat(call("PUT", "/api/v1/reviews/" + reviewId + "/like", null, Map.of()).status()).isEqualTo(401);
        Res other = call("POST", "/api/v1/auth/register", Map.of("email", "lk" + System.nanoTime() + "@test.local",
                "password", "password123", "fullName", "Người Đọc"), Map.of());
        Map<String, String> reader = bearer(other.body().get("accessToken").asString());
        call("PUT", "/api/v1/reviews/" + reviewId + "/like", null, reader);
        Res liked = call("PUT", "/api/v1/reviews/" + reviewId + "/like", null, reader);
        assertThat(liked.body().get("likes").asInt()).isEqualTo(1);
        assertThat(liked.body().get("liked").asBoolean()).isTrue();
        Res list = call("GET", "/api/v1/products/" + slug + "/reviews", null, reader);
        assertThat(list.body().toString()).contains("\"liked\":true");
        Res unliked = call("DELETE", "/api/v1/reviews/" + reviewId + "/like", null, reader);
        assertThat(unliked.body().get("likes").asInt()).isZero();
    }

    // ---------- helpers ----------
    long brandId(String slug) {
        return jdbc.sql("SELECT id FROM brands WHERE slug = :s").param("s", slug).query(Long.class).single();
    }

    String createProductWithStock(int qty) throws Exception {
        String suffix = Long.toString(System.nanoTime(), 36).toUpperCase();
        String sku = "FC-" + suffix;
        Res p = call("POST", "/api/v1/admin/products", Map.of(
                "brandId", brandId("dior"), "name", "FC " + suffix, "concentration", "EDT", "gender", "MALE",
                "variants", List.of(Map.of("sku", sku, "volumeMl", 50, "type", "FULL", "price", 500000, "costPrice", 300000))),
                admin());
        assertThat(p.status()).isEqualTo(201);
        if (qty > 0) {
            assertThat(call("POST", "/api/v1/admin/inventory/imports",
                    Map.of("items", List.of(Map.of("sku", sku, "qty", qty, "unitCost", 300000))), admin()).status()).isEqualTo(201);
        }
        assertThat(call("PATCH", "/api/v1/admin/products/" + p.body().get("id").asLong() + "/status",
                Map.of("status", "PUBLISHED"), admin()).status()).isEqualTo(200);
        return sku;
    }

    Map<String, Object> orderBody(String sku) {
        Map<String, Object> m = new HashMap<>();
        if (sku != null) m.put("items", List.of(Map.of("sku", sku, "qty", 1)));
        m.put("customerName", "Nguyễn Văn A");
        m.put("customerPhone", "0912345678");
        m.put("shippingAddress", Map.of("line1", "12 Lê Lợi", "district", "Quận 1", "province", "TP. Hồ Chí Minh"));
        m.put("paymentMethod", "COD");
        return m;
    }
}
