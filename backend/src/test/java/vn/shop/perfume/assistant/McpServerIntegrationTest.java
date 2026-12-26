package vn.shop.perfume.assistant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.shop.perfume.AbstractIntegrationTest;

/** MCP server chỉ đọc: khóa truy cập, không lộ thông tin khách, không ghi được DB. */
@TestPropertySource(properties = {"spring.ai.mcp.server.enabled=true", "app.mcp.api-key=" + McpServerIntegrationTest.KEY})
class McpServerIntegrationTest extends AbstractIntegrationTest {
    static final String KEY = "test-mcp-key-0123456789abcdef0123456789";
    @Value("${local.server.port}") int port;
    @Autowired JsonMapper json;
    @Autowired JdbcClient jdbc;
    @Autowired ShopTools tools;
    final HttpClient http = HttpClient.newHttpClient();

    HttpResponse<String> post(String path, Object body, String... headers) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        for (int i = 0; i < headers.length; i += 2) b.header(headers[i], headers[i + 1]);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    HttpResponse<String> mcp(String authorization, String method, Map<String, Object> params) throws Exception {
        Object body = Map.of("jsonrpc", "2.0", "id", 1, "method", method, "params", params);
        String accept = "application/json, text/event-stream";
        return authorization == null ? post("/mcp", body, "Accept", accept) : post("/mcp", body, "Accept", accept, "Authorization", authorization);
    }

    JsonNode result(String method, Map<String, Object> params) throws Exception {
        var r = mcp("Bearer " + KEY, method, params);
        assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
        String b = r.body();
        int data = b.indexOf("data:");
        return json.readTree(data >= 0 && !b.startsWith("{") ? b.substring(data + 5) : b).get("result");
    }

    String text(String tool, Map<String, Object> args) throws Exception {
        JsonNode r = result("tools/call", Map.of("name", tool, "arguments", args));
        assertThat(r.path("isError").asBoolean(false)).as(r.toString()).isFalse();
        return r.get("content").get(0).get("text").asString();
    }

    String placeOrder() throws Exception {
        String sku = jdbc.sql("SELECT v.sku FROM product_variants v JOIN products p ON p.id = v.product_id "
                + "WHERE v.active AND p.status = 'PUBLISHED' AND v.stock_qty - v.reserved_qty > 3 ORDER BY v.id LIMIT 1").query(String.class).single();
        var r = post("/api/v1/orders", Map.of("items", List.of(Map.of("sku", sku, "qty", 1)), "customerName", "Bimat Hoten",
                "customerPhone", "0987111222", "customerEmail", "bimat@khach.test", "paymentMethod", "COD", "note", "Bimat loinhan",
                "shippingAddress", Map.of("line1", "Bimat 12 Duong", "province", "Bimat Tinh")), "Idempotency-Key", UUID.randomUUID().toString());
        assertThat(r.statusCode()).as(r.body()).isEqualTo(201);
        return json.readTree(r.body()).get("code").asString();
    }

    @Test
    @DisplayName("Thiếu khóa, sai khóa, hoặc dùng JWT admin -> 401")
    void requiresKey() throws Exception {
        assertThat(mcp(null, "tools/list", Map.of()).statusCode()).isEqualTo(401);
        assertThat(mcp("Bearer " + KEY + "x", "tools/list", Map.of()).statusCode()).isEqualTo(401);
        String jwt = json.readTree(post("/api/v1/auth/login", Map.of("email", "admin@test.local", "password", "admin-password-123")).body())
                .get("accessToken").asString();
        assertThat(mcp("Bearer " + jwt, "tools/list", Map.of()).statusCode()).isEqualTo(401);
        // khóa MCP không mở được API quản trị
        var req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/admin/orders")).header("Authorization", "Bearer " + KEY).build();
        assertThat(http.send(req, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(401);
    }

    @Test
    @DisplayName("Đúng 6 công cụ, tất cả khai báo chỉ đọc")
    void listsOnlyReadOnlyTools() throws Exception {
        JsonNode list = result("tools/list", Map.of()).get("tools");
        Set<String> names = new HashSet<>();
        for (JsonNode t : list) {
            names.add(t.get("name").asString());
            assertThat(t.get("annotations").get("readOnlyHint").asBoolean()).as(t.toString()).isTrue();
        }
        assertThat(names).containsExactlyInAnyOrder("shop_summary", "revenue_by_day", "top_products", "waiting_orders", "order_detail", "low_stock");
    }

    @Test
    @DisplayName("Đơn mới hiện trong số liệu; không công cụ nào trả tên, SĐT, email, địa chỉ, lời nhắn")
    void ordersWithoutCustomerData() throws Exception {
        String code = placeOrder();
        String today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toString();
        String summary = text("shop_summary", Map.of());
        assertThat(json.readTree(summary).get("summary").get("ordersToday").asLong()).isPositive();
        String waiting = text("waiting_orders", Map.of("status", "NEW", "limit", 50));
        String detail = text("order_detail", Map.of("code", code.toLowerCase()));
        assertThat(waiting).contains(code);
        assertThat(json.readTree(detail).get("items").size()).isEqualTo(1);
        String all = summary + waiting + detail + text("revenue_by_day", Map.of("from", today, "to", today))
                + text("top_products", Map.of()) + text("low_stock", Map.of("threshold", 1000));
        assertThat(all).doesNotContainIgnoringCase("bimat").doesNotContain("0987111222");
    }

    @Test
    @DisplayName("Tham số sai -> lỗi dễ hiểu; lỗi SQL không lộ ra ngoài")
    void errors() throws Exception {
        JsonNode bad = result("tools/call", Map.of("name", "revenue_by_day", "arguments", Map.of("from", "26/12/2026", "to", "2026-12-26")));
        assertThat(bad.get("isError").asBoolean()).isTrue();
        assertThat(bad.toString()).contains("yyyy-MM-dd");
        assertThatThrownBy(() -> tools.run("test", () -> jdbc.sql("SELECT * FROM bang_khong_co").query().listOfRows()))
                .isInstanceOf(IllegalStateException.class).hasMessageNotContaining("bang_khong_co").hasNoCause();
    }

    @Test
    @DisplayName("PostgreSQL từ chối lệnh ghi chạy trong công cụ")
    void cannotWrite() {
        long before = jdbc.sql("SELECT sum(price) FROM product_variants").query(Long.class).single();
        assertThatThrownBy(() -> tools.run("test", () -> jdbc.sql("UPDATE product_variants SET price = price + 1").update()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.sql("SELECT sum(price) FROM product_variants").query(Long.class).single()).isEqualTo(before);
    }
}
