package vn.shop.perfume;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Chọn từng món trong giỏ để thanh toán, mua kèm deal sốc, combo. */
class DealIntegrationTest extends AbstractIntegrationTest {
    @Value("${local.server.port}") int port;
    @Autowired JsonMapper json;
    @Autowired JdbcClient jdbc;
    final HttpClient http = HttpClient.newHttpClient();
    String token;

    record Res(int status, JsonNode body) {}

    Res call(String method, String path, Object body, String... headers) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1" + path)).header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        for (int i = 0; i < headers.length; i += 2) b.header(headers[i], headers[i + 1]);
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
        return new Res(r.statusCode(), r.body().isBlank() ? null : json.readTree(r.body()));
    }

    Res admin(String method, String path, Object body) throws Exception { return call(method, path, body, "Authorization", "Bearer " + token); }

    @BeforeEach
    void login() throws Exception {
        token = call("POST", "/auth/login", Map.of("email", "admin@test.local", "password", "admin-password-123")).body().get("accessToken").asString();
    }

    record Item(String sku, String slug) {}

    Item product(long price, int stock) throws Exception {
        String sku = "DEAL-" + Long.toString(System.nanoTime(), 36).toUpperCase();
        long brand = call("GET", "/brands", null).body().get(0).get("id").asLong();
        Res p = admin("POST", "/admin/products", Map.of("brandId", brand, "name", "Deal " + sku, "concentration", "EDP", "gender", "UNISEX",
                "variants", List.of(Map.of("sku", sku, "volumeMl", 50, "type", "FULL", "price", price, "costPrice", 10_000))));
        assertThat(p.status()).isEqualTo(201);
        admin("POST", "/admin/inventory/imports", Map.of("items", List.of(Map.of("sku", sku, "qty", stock, "unitCost", 10_000)), "note", "t"));
        assertThat(admin("PATCH", "/admin/products/" + p.body().get("id").asLong() + "/status", Map.of("status", "PUBLISHED")).status()).isEqualTo(200);
        return new Item(sku, p.body().get("slug").asString());
    }

    String cart(Object... skuQty) throws Exception {
        String id = call("POST", "/cart", null).body().get("cartId").asString();
        for (int i = 0; i < skuQty.length; i += 2) {
            assertThat(call("POST", "/cart/" + id + "/items", Map.of("sku", skuQty[i], "qty", skuQty[i + 1])).status()).isEqualTo(200);
        }
        return id;
    }

    Res order(Map<String, Object> what) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("customerName", "Khách", "customerPhone", "0912345678", "paymentMethod", "COD",
                "shippingAddress", Map.of("line1", "1 Lê Lợi", "province", "Hà Nội")));
        body.putAll(what);
        return call("POST", "/orders", body, "Idempotency-Key", UUID.randomUUID().toString());
    }

    int reserved(String sku) {
        return jdbc.sql("SELECT reserved_qty FROM product_variants WHERE sku = :s").param("s", sku).query(Integer.class).single();
    }

    static Map<String, Object> item(String sku, String role, Long price) {
        Map<String, Object> m = new HashMap<>(Map.of("sku", sku, "role", role));
        m.put("dealPrice", price);
        return m;
    }

    @Test
    @DisplayName("Chỉ đặt món đã chọn, món còn lại vẫn trong giỏ; món không có trong giỏ -> 422; chọn rỗng -> 400")
    void checkoutSelectedItemsOnly() throws Exception {
        Item a = product(300_000, 5), b = product(200_000, 5);
        String cart = cart(a.sku(), 2, b.sku(), 1);
        Res q = call("POST", "/orders/quote", Map.of("cartId", cart, "selectedSkus", List.of(a.sku())));
        assertThat(q.body().get("subtotal").asLong()).isEqualTo(600_000);
        assertThat(call("POST", "/orders/quote", Map.of("cartId", cart, "selectedSkus", List.of(a.sku(), "KHONG-CO"))).status()).isEqualTo(422);
        assertThat(order(Map.of("cartId", cart, "selectedSkus", List.of())).status()).isEqualTo(400);

        Res o = order(Map.of("cartId", cart, "selectedSkus", List.of(a.sku())));
        assertThat(o.status()).isEqualTo(201);
        assertThat(o.body().get("items").size()).isEqualTo(1);
        JsonNode left = call("GET", "/cart/" + cart, null).body().get("items");
        assertThat(left.size()).isEqualTo(1);
        assertThat(left.get(0).get("sku").asString()).isEqualTo(b.sku());
        assertThat(reserved(b.sku())).isZero();
    }

    @Test
    @DisplayName("Mua kèm: báo giá và đơn cùng giá, vượt suất thì tách dòng giá thường, hủy đơn trả đủ kho, tắt deal thì về giá thường")
    void addOnDeal() throws Exception {
        Item main = product(1_000_000, 5), extra = product(200_000, 5);
        Res d = admin("POST", "/admin/deals", Map.of("name", "Deal sốc", "type", "ADD_ON", "maxPerMain", 1,
                "items", List.of(item(main.sku(), "MAIN", null), item(extra.sku(), "ADD_ON", 99_000L))));
        assertThat(d.status()).isEqualTo(201);

        JsonNode shown = call("GET", "/deals?product=" + main.slug(), null).body();
        assertThat(shown.size()).isEqualTo(1);
        assertThat(shown.get(0).get("items").size()).isEqualTo(2);
        assertThat(call("GET", "/deals?product=" + extra.slug(), null).body().size()).as("trang sản phẩm kèm không hiện").isZero();

        Map<String, Object> body = Map.of("items", List.of(Map.of("sku", main.sku(), "qty", 1), Map.of("sku", extra.sku(), "qty", 3)));
        long expected = 1_000_000 + 99_000 + 2 * 200_000;
        assertThat(call("POST", "/orders/quote", body).body().get("subtotal").asLong()).isEqualTo(expected);
        // chỉ mua sản phẩm kèm -> giá thường
        assertThat(call("POST", "/orders/quote", Map.of("items", List.of(Map.of("sku", extra.sku(), "qty", 1)))).body().get("subtotal").asLong())
                .isEqualTo(200_000);

        Res o = order(body);
        assertThat(o.body().get("subtotal").asLong()).isEqualTo(expected);
        assertThat(o.body().get("items").size()).isEqualTo(3);
        assertThat(reserved(extra.sku())).isEqualTo(3);
        String code = o.body().get("code").asString();
        assertThat(admin("PATCH", "/admin/orders/" + code + "/status", Map.of("status", "CANCELLED")).status()).isEqualTo(200);
        assertThat(reserved(extra.sku())).isZero();

        admin("PATCH", "/admin/deals/" + d.body().get("id").asLong(), Map.of("active", false));
        assertThat(call("POST", "/orders/quote", body).body().get("subtotal").asLong()).isEqualTo(1_600_000);
        assertThat(call("GET", "/deals?product=" + main.slug(), null).body().size()).isZero();
    }

    @Test
    @DisplayName("Combo mua 2 giảm 10%; đang flash sale rẻ hơn thì giữ giá flash sale, không cộng dồn")
    void comboDealAndFlashSale() throws Exception {
        Item a = product(500_000, 5), b = product(300_000, 5);
        assertThat(admin("POST", "/admin/deals", Map.of("name", "Combo", "type", "COMBO", "minQty", 2, "percent", 10,
                "items", List.of(item(a.sku(), "COMBO", null), item(b.sku(), "COMBO", null)))).status()).isEqualTo(201);
        Map<String, Object> both = Map.of("items", List.of(Map.of("sku", a.sku(), "qty", 1), Map.of("sku", b.sku(), "qty", 1)));
        assertThat(call("POST", "/orders/quote", both).body().get("subtotal").asLong()).isEqualTo(720_000);

        admin("POST", "/admin/flash-sales", Map.of("name", "FS", "startsAt", "2020-01-01T00:00:00Z", "endsAt", "2099-01-01T00:00:00Z",
                "items", List.of(Map.of("sku", a.sku(), "salePrice", 400_000, "quota", 5))));
        Res o = order(both);
        assertThat(o.body().get("subtotal").asLong()).isEqualTo(400_000 + 270_000);
        assertThat(jdbc.sql("SELECT sold_qty FROM flash_sale_items fi JOIN product_variants v ON v.id = fi.variant_id WHERE v.sku = :s")
                .param("s", a.sku()).query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("Tạo deal sai bị từ chối; khách không gọi được API quản trị")
    void invalidDeals() throws Exception {
        Item a = product(100_000, 1), b = product(100_000, 1);
        assertThat(admin("POST", "/admin/deals", Map.of("name", "x", "type", "ADD_ON", "items", List.of(item(a.sku(), "MAIN", null)))).status()).isEqualTo(400);
        assertThat(admin("POST", "/admin/deals", Map.of("name", "x", "type", "ADD_ON",
                "items", List.of(item(a.sku(), "MAIN", null), item(b.sku(), "ADD_ON", 100_000L)))).status()).as("giá kèm không thấp hơn").isEqualTo(400);
        assertThat(admin("POST", "/admin/deals", Map.of("name", "x", "type", "COMBO", "items", List.of(item(a.sku(), "COMBO", null)))).status()).isEqualTo(400);
        assertThat(call("GET", "/admin/deals", null).status()).isEqualTo(401);
    }
}
