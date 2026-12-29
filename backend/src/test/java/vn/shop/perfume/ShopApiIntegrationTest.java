package vn.shop.perfume;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ShopApiIntegrationTest extends AbstractIntegrationTest {
    @Value("${local.server.port}") int port;
    @Autowired JsonMapper json;
    @Autowired JdbcClient jdbc;

    final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
    String adminToken;

    record Res(int status, JsonNode body, HttpHeadersView headers) {}
    record HttpHeadersView(java.net.http.HttpHeaders h) { String first(String n) { return h.firstValue(n).orElse(null); } }

    Res call(String method, String path, Object body, Map<String, String> headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body instanceof String s ? s : json.writeValueAsString(body)));
        headers.forEach(b::header);
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        JsonNode node = r.body() == null || r.body().isBlank() ? null : json.readTree(r.body());
        return new Res(r.statusCode(), node, new HttpHeadersView(r.headers()));
    }

    Res get(String path) throws Exception { return call("GET", path, null, Map.of()); }

    Map<String, String> admin() { return Map.of("Authorization", "Bearer " + adminToken); }

    @BeforeEach
    void login() throws Exception {
        Res r = call("POST", "/api/v1/auth/login", Map.of("email", "admin@test.local", "password", "admin-password-123"), Map.of());
        assertThat(r.status()).isEqualTo(200);
        adminToken = r.body().get("accessToken").asString();
    }

    @Test
    void searchIsAccentInsensitiveAndFilters() throws Exception {
        Res r = get("/api/v1/products?q=" + URLEncoder.encode("sauvage", StandardCharsets.UTF_8));
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().get("content").get(0).get("slug").asString()).isEqualTo("dior-sauvage-edp");

        // tìm không dấu theo mô tả: "ho phach" khớp "hổ phách"
        Res r2 = get("/api/v1/products?q=ho+phach");
        assertThat(r2.body().get("totalElements").asLong()).isGreaterThanOrEqualTo(1);

        Res decants = get("/api/v1/products?type=DECANT&maxPrice=400000");
        List<String> slugs = new ArrayList<>();
        decants.body().get("content").forEach(n -> slugs.add(n.get("slug").asString()));
        assertThat(slugs).contains("dior-sauvage-edp").doesNotContain("le-labo-santal-33-edp");

        Res byNote = get("/api/v1/products?note=hoa-hong");
        List<String> noteSlugs = new ArrayList<>();
        byNote.body().get("content").forEach(n -> noteSlugs.add(n.get("slug").asString()));
        assertThat(noteSlugs).contains("chanel-coco-mademoiselle-edp").doesNotContain("dior-sauvage-edp");
    }

    @Test
    void detailAndSlugRedirect() throws Exception {
        Res d = get("/api/v1/products/le-labo-santal-33-edp");
        assertThat(d.status()).isEqualTo(200);
        assertThat(d.body().get("variants").size()).isEqualTo(1);
        assertThat(d.body().get("notes").size()).isEqualTo(2);

        long id = jdbc.sql("SELECT id FROM products WHERE slug = 'le-labo-santal-33-edp'").query(Long.class).single();
        Map<String, Object> body = new HashMap<>(Map.of("brandId", brandId("le-labo"), "name", "Santal 33",
                "slug", "le-labo-santal-33", "concentration", "EDP", "gender", "UNISEX"));
        Res upd = call("PUT", "/api/v1/admin/products/" + id, body, admin());
        assertThat(upd.status()).isEqualTo(200);

        Res old = get("/api/v1/products/le-labo-santal-33-edp");
        assertThat(old.status()).isEqualTo(301);
        assertThat(old.headers().first("Location")).isEqualTo("/api/v1/products/le-labo-santal-33");

        // đổi lại slug cũ -> không vòng lặp redirect
        body.put("slug", "le-labo-santal-33-edp");
        call("PUT", "/api/v1/admin/products/" + id, body, admin());
        assertThat(get("/api/v1/products/le-labo-santal-33-edp").status()).isEqualTo(200);
        assertThat(get("/api/v1/products/le-labo-santal-33").status()).isEqualTo(301);
    }

    @Test
    void adminEndpointsRequireStaffRole() throws Exception {
        assertThat(call("POST", "/api/v1/admin/brands", Map.of("name", "X"), Map.of()).status()).isEqualTo(401);
        Res reg = call("POST", "/api/v1/auth/register", Map.of("email", "kh" + System.nanoTime() + "@test.local",
                "password", "password123", "fullName", "Khách"), Map.of());
        assertThat(reg.status()).isEqualTo(201);
        String customer = reg.body().get("accessToken").asString();
        assertThat(call("POST", "/api/v1/admin/brands", Map.of("name", "X"),
                Map.of("Authorization", "Bearer " + customer)).status()).isEqualTo(403);

        // refresh token xoay vòng: dùng lại token cũ bị từ chối
        String refresh = reg.body().get("refreshToken").asString();
        assertThat(call("POST", "/api/v1/auth/refresh", Map.of("refreshToken", refresh), Map.of()).status()).isEqualTo(200);
        assertThat(call("POST", "/api/v1/auth/refresh", Map.of("refreshToken", refresh), Map.of()).status()).isEqualTo(401);
    }

    @Test
    void cartThenCodOrderIsIdempotentAndFlowsThroughStatuses() throws Exception {
        String sku = createProductWithStock(3);
        String cartId = call("POST", "/api/v1/cart", null, Map.of()).body().get("cartId").asString();
        Res cart = call("POST", "/api/v1/cart/" + cartId + "/items", Map.of("sku", sku, "qty", 2), Map.of());
        assertThat(cart.body().get("totalQty").asInt()).isEqualTo(2);

        Map<String, Object> order = orderBody(null);
        order.put("cartId", cartId);
        order.remove("items");
        String key = UUID.randomUUID().toString();

        Res noKey = call("POST", "/api/v1/orders", order, Map.of());
        assertThat(noKey.status()).isEqualTo(400);

        Res first = call("POST", "/api/v1/orders", order, Map.of("Idempotency-Key", key));
        assertThat(first.status()).isEqualTo(201);
        String code = first.body().get("code").asString();
        assertThat(first.body().get("status").asString()).isEqualTo("NEW");
        assertThat(first.body().get("subtotal").asLong()).isEqualTo(2 * 500000);
        assertThat(first.body().get("shippingFee").asLong()).isEqualTo(0); // >= 1.000.000 miễn phí
        assertThat(reserved(sku)).isEqualTo(2);

        // gửi lại cùng key (giỏ đã bị xóa nhưng nội dung request giống hệt) -> trả lại đơn cũ, không giữ thêm kho
        Res replay = call("POST", "/api/v1/orders", order, Map.of("Idempotency-Key", key));
        assertThat(replay.status()).isEqualTo(200);
        assertThat(replay.headers().first("Idempotent-Replayed")).isEqualTo("true");
        assertThat(replay.body().get("code").asString()).isEqualTo(code);
        assertThat(reserved(sku)).isEqualTo(2);

        // cùng key, nội dung khác -> 422
        order.put("note", "khác");
        assertThat(call("POST", "/api/v1/orders", order, Map.of("Idempotency-Key", key)).status()).isEqualTo(422);

        // tra cứu cần đúng SĐT
        assertThat(get("/api/v1/orders/" + code).status()).isEqualTo(404);
        assertThat(get("/api/v1/orders/" + code + "?phone=0912345678").status()).isEqualTo(200);

        // không nhảy cóc trạng thái
        assertThat(call("PATCH", "/api/v1/admin/orders/" + code + "/status", Map.of("status", "DELIVERED"), admin()).status()).isEqualTo(409);
        assertThat(call("PATCH", "/api/v1/admin/orders/" + code + "/status", Map.of("status", "CONFIRMED"), admin()).status()).isEqualTo(200);
        assertThat(call("PATCH", "/api/v1/admin/orders/" + code + "/status", Map.of("status", "SHIPPING"), admin()).status()).isEqualTo(200);
        assertThat(stock(sku)).isEqualTo(1);
        assertThat(reserved(sku)).isEqualTo(0);
        Res delivered = call("PATCH", "/api/v1/admin/orders/" + code + "/status", Map.of("status", "DELIVERED"), admin());
        assertThat(delivered.body().get("paymentStatus").asString()).isEqualTo("PAID");
    }

    @Test
    void cancelReleasesReservation() throws Exception {
        String sku = createProductWithStock(2);
        Res o = call("POST", "/api/v1/orders", orderBody(sku), Map.of("Idempotency-Key", UUID.randomUUID().toString()));
        assertThat(o.status()).isEqualTo(201);
        assertThat(reserved(sku)).isEqualTo(1);
        call("PATCH", "/api/v1/admin/orders/" + o.body().get("code").asString() + "/status",
                Map.of("status", "CANCELLED", "note", "Khách hủy"), admin());
        assertThat(reserved(sku)).isEqualTo(0);
        assertThat(stock(sku)).isEqualTo(2);
    }

    /** Kịch bản mục 11: 100 request cùng mua 1 sản phẩm còn 5 -> đúng 5 đơn thành công. */
    @Test
    void concurrentOrdersNeverOversell() throws Exception {
        String sku = createProductWithStock(5);
        int threads = 100;
        ExecutorService pool = Executors.newFixedThreadPool(32);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger created = new AtomicInteger(), outOfStock = new AtomicInteger(), other = new AtomicInteger();
        List<Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            fs.add(pool.submit(() -> {
                start.await();
                Res r = call("POST", "/api/v1/orders", orderBody(sku), Map.of("Idempotency-Key", UUID.randomUUID().toString()));
                if (r.status() == 201) created.incrementAndGet();
                else if (r.status() == 409) outOfStock.incrementAndGet();
                else other.incrementAndGet();
                return null;
            }));
        }
        start.countDown();
        for (Future<?> f : fs) f.get(60, TimeUnit.SECONDS);
        pool.shutdown();

        assertThat(created.get()).isEqualTo(5);
        assertThat(outOfStock.get()).isEqualTo(95);
        assertThat(other.get()).isZero();
        assertThat(reserved(sku)).isEqualTo(5);
        assertThat(stock(sku)).isEqualTo(5);
    }

    @Test
    void sameKeyInParallelCreatesOneOrder() throws Exception {
        String sku = createProductWithStock(10);
        String key = UUID.randomUUID().toString();
        ExecutorService pool = Executors.newFixedThreadPool(10);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Res>> fs = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            fs.add(pool.submit(() -> { start.await(); return call("POST", "/api/v1/orders", orderBody(sku), Map.of("Idempotency-Key", key)); }));
        }
        start.countDown();
        Set<String> codes = new HashSet<>();
        for (Future<Res> f : fs) {
            Res r = f.get(30, TimeUnit.SECONDS);
            assertThat(r.status()).isIn(200, 201);
            codes.add(r.body().get("code").asString());
        }
        pool.shutdown();
        assertThat(codes).hasSize(1);
        assertThat(reserved(sku)).isEqualTo(1);
    }

    @Test
    void importUpdatesWeightedAverageCost() throws Exception {
        String sku = createProductWithStock(0);
        call("POST", "/api/v1/admin/inventory/imports", Map.of("items", List.of(Map.of("sku", sku, "qty", 2, "unitCost", 100000))), admin());
        call("POST", "/api/v1/admin/inventory/imports", Map.of("items", List.of(Map.of("sku", sku, "qty", 2, "unitCost", 200000))), admin());
        long cost = jdbc.sql("SELECT cost_price FROM product_variants WHERE sku = :s").param("s", sku).query(Long.class).single();
        assertThat(cost).isEqualTo(150000);
        assertThat(stock(sku)).isEqualTo(4);
        Res adj = call("POST", "/api/v1/admin/inventory/adjustments", Map.of("sku", sku, "qtyChange", -10, "note", "kiểm kê"), admin());
        assertThat(adj.status()).isEqualTo(409);
    }

    @Test
    void flashSalePriceAndCouponAreAppliedAndReleasedOnCancel() throws Exception {
        String sku = "DIOR-SAUVAGE-EDP-10";
        String phone = "09" + String.format("%08d", Math.abs(System.nanoTime()) % 100_000_000);
        Map<String, Object> items = Map.of("items", List.of(Map.of("sku", sku, "qty", 2)), "couponCode", "chao10", "customerPhone", phone);

        Res quote = call("POST", "/api/v1/orders/quote", items, Map.of());
        assertThat(quote.status()).isEqualTo(200);
        assertThat(quote.body().get("items").get(0).get("unitPrice").asLong()).isEqualTo(329000);
        assertThat(quote.body().get("discount").asLong()).isEqualTo(65800);
        assertThat(quote.body().get("total").asLong()).isEqualTo(658000 - 65800 + 30000);

        Map<String, Object> body = orderBody(null);
        body.put("items", List.of(Map.of("sku", sku, "qty", 2)));
        body.put("customerPhone", phone);
        body.put("couponCode", "CHAO10");
        int soldBefore = flashSold(sku);
        Res o = call("POST", "/api/v1/orders", body, Map.of("Idempotency-Key", UUID.randomUUID().toString()));
        assertThat(o.status()).isEqualTo(201);
        assertThat(o.body().get("total").asLong()).isEqualTo(622200);
        assertThat(o.body().get("items").get(0).get("listPrice").asLong()).isEqualTo(390000);
        assertThat(flashSold(sku)).isEqualTo(soldBefore + 2);

        // mã dùng 1 lần / SĐT
        Res again = call("POST", "/api/v1/orders", body, Map.of("Idempotency-Key", UUID.randomUUID().toString()));
        assertThat(again.status()).isEqualTo(422);
        assertThat(flashSold(sku)).isEqualTo(soldBefore + 2); // rollback trả suất flash

        call("PATCH", "/api/v1/admin/orders/" + o.body().get("code").asString() + "/status", Map.of("status", "CANCELLED"), admin());
        assertThat(flashSold(sku)).isEqualTo(soldBefore);
        Res afterCancel = call("POST", "/api/v1/orders", body, Map.of("Idempotency-Key", UUID.randomUUID().toString()));
        assertThat(afterCancel.status()).isEqualTo(201);
        call("PATCH", "/api/v1/admin/orders/" + afterCancel.body().get("code").asString() + "/status", Map.of("status", "CANCELLED"), admin());

        Res bad = call("POST", "/api/v1/orders/quote", Map.of("items", List.of(Map.of("sku", sku, "qty", 1)), "couponCode", "GIAM50K"), Map.of());
        assertThat(bad.body().get("couponError").asString()).contains("tối thiểu");
        assertThat(bad.body().get("discount").asLong()).isZero();
    }

    @Test
    void customerAccountReviewWishlistAndCancel() throws Exception {
        String email = "kh" + System.nanoTime() + "@test.local";
        Res reg = call("POST", "/api/v1/auth/register", Map.of("email", email, "password", "password123", "fullName", "Trần Thị Bích"), Map.of());
        Map<String, String> me = Map.of("Authorization", "Bearer " + reg.body().get("accessToken").asString());

        String sku = createProductWithStock(5);
        String slug = jdbc.sql("SELECT p.slug FROM products p JOIN product_variants v ON v.product_id = p.id WHERE v.sku = :s")
                .param("s", sku).query(String.class).single();

        // địa chỉ: địa chỉ đầu tiên tự thành mặc định
        Res addr = call("POST", "/api/v1/me/addresses", Map.of("recipient", "Bích", "phone", "0987654321", "line1", "1 Hàng Bài", "province", "Hà Nội"), me);
        assertThat(addr.status()).isEqualTo(201);
        assertThat(addr.body().get(0).get("isDefault").asBoolean()).isTrue();

        // yêu thích
        assertThat(call("PUT", "/api/v1/me/wishlist/" + slug, null, me).status()).isEqualTo(204);
        assertThat(call("GET", "/api/v1/me/wishlist", null, me).body().get(0).get("slug").asString()).isEqualTo(slug);

        // chưa mua -> chưa được đánh giá
        assertThat(call("GET", "/api/v1/products/" + slug + "/reviews/eligibility", null, me).body().get("canReview").asBoolean()).isFalse();
        assertThat(call("POST", "/api/v1/products/" + slug + "/reviews", Map.of("rating", 5), me).status()).isEqualTo(422);

        // khách tự hủy đơn NEW
        Res o1 = call("POST", "/api/v1/orders", orderBody(sku), Map.of("Idempotency-Key", UUID.randomUUID().toString(), "Authorization", me.get("Authorization")));
        assertThat(call("POST", "/api/v1/me/orders/" + o1.body().get("code").asString() + "/cancel", Map.of("reason", "đặt nhầm"), me).body()
                .get("status").asString()).isEqualTo("CANCELLED");
        assertThat(reserved(sku)).isZero();

        // mua, giao xong -> được đánh giá 1 lần
        Res o2 = call("POST", "/api/v1/orders", orderBody(sku), Map.of("Idempotency-Key", UUID.randomUUID().toString(), "Authorization", me.get("Authorization")));
        String code = o2.body().get("code").asString();
        for (String st : List.of("CONFIRMED", "SHIPPING", "DELIVERED")) {
            call("PATCH", "/api/v1/admin/orders/" + code + "/status", Map.of("status", st), admin());
        }
        // khách không hủy được đơn đã giao
        assertThat(call("POST", "/api/v1/me/orders/" + code + "/cancel", null, me).status()).isEqualTo(409);
        Res mine = call("GET", "/api/v1/me/orders?status=DELIVERED", null, me);
        assertThat(mine.body().get("content").get(0).get("history").size()).isEqualTo(4);

        assertThat(call("GET", "/api/v1/products/" + slug + "/reviews/eligibility", null, me).body().get("canReview").asBoolean()).isTrue();
        Res rv = call("POST", "/api/v1/products/" + slug + "/reviews", Map.of("rating", 5, "content", "Thơm lâu"), me);
        assertThat(rv.status()).isEqualTo(201);
        assertThat(rv.body().get("author").asString()).isEqualTo("Trần T*** B***");
        assertThat(call("POST", "/api/v1/products/" + slug + "/reviews", Map.of("rating", 4), me).status()).isEqualTo(409);
        Res detail = get("/api/v1/products/" + slug);
        assertThat(detail.body().get("ratingCount").asInt()).isEqualTo(1);
        assertThat(detail.body().get("soldCount").asInt()).isEqualTo(1);
    }

    @Test
    void homepageAndAdminEndpoints() throws Exception {
        assertThat(get("/api/v1/flash-sales/current").body().get("items").size()).isGreaterThan(0);
        assertThat(get("/api/v1/banners").body().size()).isGreaterThan(0);
        assertThat(get("/api/v1/coupons").body().size()).isGreaterThan(0);
        Res shop = get("/api/v1/shop");
        assertThat(shop.body().get("productCount").asInt()).isGreaterThan(0);
        assertThat(shop.body().get("shipping").get("freeThreshold").asLong()).isPositive();
        Res sug = get("/api/v1/products/suggest?q=dio");
        assertThat(sug.body().get(0).get("type").asString()).isEqualTo("brand");
        assertThat(get("/api/v1/products?flashSale=true").body().get("totalElements").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(get("/api/v1/products?sort=best_selling&category=nuoc-hoa-nam").status()).isEqualTo(200);
        assertThat(get("/api/v1/products/dior-sauvage-edp/related").status()).isEqualTo(200);
        for (String path : List.of("/api/v1/admin/dashboard/summary", "/api/v1/admin/dashboard/overview", "/api/v1/admin/dashboard/overview?days=90", "/api/v1/admin/reports/daily", "/api/v1/admin/reports/top-products",
                "/api/v1/admin/orders/counts", "/api/v1/admin/coupons", "/api/v1/admin/flash-sales", "/api/v1/admin/reviews",
                "/api/v1/admin/products?q=dior", "/api/v1/admin/orders?q=09",
                "/api/v1/admin/products", "/api/v1/admin/products?status=PUBLISHED", "/api/v1/admin/orders", "/api/v1/admin/orders?status=NEW")) {
            assertThat(call("GET", path, null, admin()).status()).as(path).isEqualTo(200);
        }
        Res fs = call("POST", "/api/v1/admin/flash-sales", Map.of("name", "Test", "startsAt", "2030-01-01T00:00:00Z",
                "endsAt", "2030-01-02T00:00:00Z", "items", List.of(Map.of("sku", "LELABO-SANTAL33-EDP-10", "salePrice", 500000, "quota", 3))), admin());
        assertThat(fs.status()).isEqualTo(201);
        Res cp = call("POST", "/api/v1/admin/coupons", Map.of("code", "T" + Long.toString(System.nanoTime(), 36).toUpperCase(), "type", "FIXED", "value", 20000), admin());
        assertThat(cp.status()).isEqualTo(201);
    }

    @Test
    void trackingFeedsDashboardOverview() throws Exception {
        String vid = UUID.randomUUID().toString();
        assertThat(call("POST", "/api/v1/track", Map.of("visitorId", vid, "type", "SESSION_START", "path", "/",
                "referrer", "https://www.google.com.vn/search?q=nuoc+hoa"), Map.of()).status()).isEqualTo(204);
        for (String type : List.of("PAGE_VIEW", "PRODUCT_VIEW", "ADD_TO_CART", "BEGIN_CHECKOUT")) {
            assertThat(call("POST", "/api/v1/track", Map.of("visitorId", vid, "type", type, "path", "/nuoc-hoa/dior/dior-sauvage-edp",
                    "productSlug", "dior-sauvage-edp"), Map.of()).status()).as(type).isEqualTo(204);
        }
        assertThat(call("POST", "/api/v1/track", Map.of("visitorId", vid, "type", "DROP_TABLE"), Map.of()).status()).isEqualTo(400);
        assertThat(call("POST", "/api/v1/track", Map.of("visitorId", "<script>", "type", "PAGE_VIEW"), Map.of()).status()).isEqualTo(400);
        assertThat(get("/api/v1/admin/dashboard/overview").status()).isEqualTo(401);

        Res o = call("GET", "/api/v1/admin/dashboard/overview?days=7", null, admin());
        assertThat(o.status()).isEqualTo(200);
        assertThat(o.body().get("days").asInt()).isEqualTo(7);
        assertThat(o.body().get("visitors").get("current").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(o.body().get("trackingSince").isNull()).isFalse();
        assertThat(o.body().get("funnel").get("productViews").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(o.body().get("funnel").get("checkout").asLong()).isGreaterThanOrEqualTo(1);
        boolean search = false;
        for (JsonNode n : o.body().get("sources")) search |= n.get("name").asString().equals("SEARCH");
        assertThat(search).isTrue();

        String month = java.time.YearMonth.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toString();
        Res t = call("PUT", "/api/v1/admin/dashboard/target", Map.of("month", month, "amount", 5_000_000), admin());
        assertThat(t.status()).isEqualTo(200);
        assertThat(t.body().get("target").asLong()).isEqualTo(5_000_000);
        assertThat(call("PUT", "/api/v1/admin/dashboard/target", Map.of("month", "12-2026", "amount", 1), admin()).status()).isEqualTo(400);
        assertThat(call("GET", "/api/v1/admin/dashboard/overview", null, admin()).body().get("monthly").get("target").asLong()).isEqualTo(5_000_000);
    }

    @Test
    void adminDeletesProductsCategoriesAndUploadsImages() throws Exception {
        // Sản phẩm mới, chưa có đơn/nhập kho -> xóa được
        String suffix = Long.toString(System.nanoTime(), 36).toUpperCase();
        Res p = call("POST", "/api/v1/admin/products", Map.of("brandId", brandId("dior"), "name", "Del " + suffix,
                "concentration", "EDT", "gender", "MALE",
                "variants", List.of(Map.of("sku", "DEL-" + suffix, "volumeMl", 50, "type", "FULL", "price", 1000, "costPrice", 0))), admin());
        assertThat(p.status()).isEqualTo(201);
        long pid = p.body().get("id").asLong();
        assertThat(call("DELETE", "/api/v1/admin/products/" + pid, null, admin()).status()).isEqualTo(204);
        assertThat(call("GET", "/api/v1/admin/products/" + pid, null, admin()).status()).isEqualTo(404);

        // Trùng tên -> slug tự thêm hậu tố; tự nhập slug trùng -> 409 có thông báo rõ
        Map<String, Object> dup = Map.of("brandId", brandId("dior"), "name", "Dup " + suffix, "concentration", "EDT", "gender", "MALE");
        Res d1 = call("POST", "/api/v1/admin/products", dup, admin());
        Res d2 = call("POST", "/api/v1/admin/products", dup, admin());
        assertThat(d2.status()).isEqualTo(201);
        String s1 = d1.body().get("slug").asString();
        assertThat(d2.body().get("slug").asString()).isEqualTo(s1 + "-2");
        Map<String, Object> taken = new java.util.HashMap<>(dup);
        taken.put("slug", s1);
        Res d3 = call("POST", "/api/v1/admin/products", taken, admin());
        assertThat(d3.status()).isEqualTo(409);
        assertThat(d3.body().get("detail").asString()).contains("đã được dùng");
        call("DELETE", "/api/v1/admin/products/" + d1.body().get("id").asLong(), null, admin());
        call("DELETE", "/api/v1/admin/products/" + d2.body().get("id").asLong(), null, admin());

        // Sản phẩm đã nhập kho -> 409
        String sku = createProductWithStock(1);
        long usedId = jdbc.sql("SELECT product_id FROM product_variants WHERE sku = :s").param("s", sku).query(Long.class).single();
        assertThat(call("DELETE", "/api/v1/admin/products/" + usedId, null, admin()).status()).isEqualTo(409);

        // Danh mục: cha có con -> 409; tự làm cha của chính nó -> 422; xóa con rồi cha -> 204
        Res parent = call("POST", "/api/v1/admin/categories", Map.of("name", "Cha " + suffix), admin());
        assertThat(parent.status()).isEqualTo(201);
        long parentId = parent.body().get("id").asLong();
        Res child = call("POST", "/api/v1/admin/categories", Map.of("name", "Con " + suffix, "parentId", parentId), admin());
        long childId = child.body().get("id").asLong();
        assertThat(call("PUT", "/api/v1/admin/categories/" + parentId, Map.of("name", "Cha", "parentId", childId), admin()).status()).isEqualTo(422);
        assertThat(call("DELETE", "/api/v1/admin/categories/" + parentId, null, admin()).status()).isEqualTo(409);
        assertThat(call("DELETE", "/api/v1/admin/categories/" + childId, null, admin()).status()).isEqualTo(204);
        assertThat(call("DELETE", "/api/v1/admin/categories/" + parentId, null, admin()).status()).isEqualTo(204);
        assertThat(call("DELETE", "/api/v1/admin/categories/999999", null, admin()).status()).isEqualTo(404);

        // Upload: PNG hợp lệ -> 201 và tải lại được công khai; file giả mạo -> 400
        byte[] png = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==");
        HttpResponse<String> up = upload("a.png", "image/png", png);
        assertThat(up.statusCode()).isEqualTo(201);
        String url = json.readTree(up.body()).get("url").asString();
        // PNG có kênh trong suốt -> giữ PNG, tạo 3 kích thước; url chính là bản large
        assertThat(url).startsWith("/uploads/products/").endsWith("-1200.png");
        assertThat(json.readTree(up.body()).get("variants").get("thumb").asString()).endsWith("-160.png");
        HttpResponse<byte[]> img = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + url)).build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(img.statusCode()).isEqualTo(200);
        assertThat(javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(img.body())).getWidth()).isEqualTo(1);
        assertThat(upload("x.png", "image/png", "<svg onload=alert(1)>".getBytes(StandardCharsets.UTF_8)).statusCode()).isEqualTo(400);
    }

    HttpResponse<String> upload(String filename, String type, byte[] data) throws Exception {
        String boundary = "----b" + System.nanoTime();
        var out = new java.io.ByteArrayOutputStream();
        out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + filename
                + "\"\r\nContent-Type: " + type + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(data);
        out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/admin/uploads/images"))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .header("Authorization", "Bearer " + adminToken)
                .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build();
        return http.send(req, HttpResponse.BodyHandlers.ofString());
    }

    int flashSold(String sku) {
        return jdbc.sql("SELECT coalesce(sum(fi.sold_qty), 0) FROM flash_sale_items fi JOIN product_variants v ON v.id = fi.variant_id WHERE v.sku = :s")
                .param("s", sku).query(Integer.class).single();
    }

    // ---------- helpers ----------
    long brandId(String slug) {
        return jdbc.sql("SELECT id FROM brands WHERE slug = :s").param("s", slug).query(Long.class).single();
    }

    int reserved(String sku) {
        return jdbc.sql("SELECT reserved_qty FROM product_variants WHERE sku = :s").param("s", sku).query(Integer.class).single();
    }

    int stock(String sku) {
        return jdbc.sql("SELECT stock_qty FROM product_variants WHERE sku = :s").param("s", sku).query(Integer.class).single();
    }

    /** Tạo sản phẩm qua API admin, nhập kho qua phiếu nhập, xuất bản. Trả về SKU. */
    String createProductWithStock(int qty) throws Exception {
        String suffix = Long.toString(System.nanoTime(), 36).toUpperCase();
        String sku = "TEST-" + suffix;
        Res p = call("POST", "/api/v1/admin/products", Map.of(
                "brandId", brandId("dior"), "name", "Test " + suffix, "concentration", "EDT", "gender", "MALE",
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
