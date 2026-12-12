package vn.shop.perfume.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.shop.perfume.AbstractIntegrationTest;

/**
 * Đầu-cuối với khóa GIẢ và cổng giả (HTTP server trong test đóng vai MoMo/ZaloPay):
 * trang thanh toán liệt kê phương thức -> đặt đơn trả trước (PENDING_PAYMENT) -> tạo link -> IPN/redirect/tra cứu
 * -> đơn PAID + CONFIRMED, sự kiện OrderPaid vào outbox (gửi n8n). Chuyển khoản VietQR: admin xác nhận tay.
 */
class OnlinePaymentsIntegrationTest extends AbstractIntegrationTest {
    static final HttpServer STUB;
    /** Kết quả mà "MoMo giả" trả cho API query; "ZaloPay giả" luôn trả chưa thanh toán (3). */
    static final AtomicReference<String> MOMO_QUERY = new AtomicReference<>("{\"resultCode\":1000}");
    /** Body các sự kiện "n8n giả" nhận được. */
    static final List<String> N8N = new java.util.concurrent.CopyOnWriteArrayList<>();

    static {
        try {
            STUB = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            STUB.createContext("/v2/gateway/api/create", ex -> reply(ex, "{\"resultCode\":0,\"payUrl\":\"https://test-payment.momo.vn/pay/fake\"}"));
            STUB.createContext("/v2/gateway/api/query", ex -> reply(ex, MOMO_QUERY.get()));
            STUB.createContext("/v2/create", ex -> reply(ex, "{\"return_code\":1,\"order_url\":\"https://sbgateway.zalopay.vn/openinapp?order=fake\"}"));
            STUB.createContext("/v2/query", ex -> reply(ex, "{\"return_code\":3}"));
            STUB.createContext("/n8n", ex -> {
                N8N.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                reply(ex, "{}");
            });
            STUB.start();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static void reply(com.sun.net.httpserver.HttpExchange ex, String json) throws java.io.IOException {
        ex.getRequestBody().readAllBytes();
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(200, b.length);
        ex.getResponseBody().write(b);
        ex.close();
    }

    @AfterAll
    static void stop() { STUB.stop(0); }

    @DynamicPropertySource
    static void gateways(DynamicPropertyRegistry r) {
        String base = "http://127.0.0.1:" + STUB.getAddress().getPort();
        r.add("app.payment.momo.partner-code", () -> "MOMOTEST");
        r.add("app.payment.momo.access-key", () -> "fake-access");
        r.add("app.payment.momo.secret-key", () -> "fake-momo-secret");
        r.add("app.payment.momo.endpoint", () -> base);
        r.add("app.payment.zalopay.app-id", () -> "2553");
        r.add("app.payment.zalopay.key1", () -> "fake-key1");
        r.add("app.payment.zalopay.key2", () -> "fake-key2");
        r.add("app.payment.zalopay.endpoint", () -> base);
        r.add("app.n8n.webhook-url", () -> base + "/n8n");
        r.add("app.payment.bank.bin", () -> "970436");
        r.add("app.payment.bank.account-no", () -> "0000000000");
        r.add("app.payment.bank.account-name", () -> "SHOP TEST");
        r.add("app.payment.bank.bank-name", () -> "Vietcombank");
    }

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

    Map<String, String> admin() throws Exception {
        Res login = call("POST", "/api/v1/auth/login", Map.of("email", "admin@test.local", "password", "admin-password-123"), Map.of());
        return Map.of("Authorization", "Bearer " + login.body().get("accessToken").asString());
    }

    static final String PHONE = "0912345678";

    Res place(String method) throws Exception {
        long productId = jdbc.sql("SELECT id FROM products WHERE slug = 'dior-sauvage-edp'").query(Long.class).single();
        String sku = "OP-" + Long.toString(System.nanoTime(), 36).toUpperCase();
        jdbc.sql("""
                INSERT INTO product_variants(product_id, sku, volume_ml, type, price, cost_price, stock_qty)
                VALUES (:p, :s, 5, 'DECANT', 150000, 80000, 5)
                """).param("p", productId).param("s", sku).update();
        return call("POST", "/api/v1/orders", Map.of("items", List.of(Map.of("sku", sku, "qty", 1)),
                "customerName", "Pay Test", "customerPhone", PHONE, "paymentMethod", method,
                "shippingAddress", Map.of("line1", "1 Test", "province", "Hà Nội")), Map.of("Idempotency-Key", UUID.randomUUID().toString()));
    }

    String order(String code, String col) {
        return jdbc.sql("SELECT " + col + " FROM orders WHERE code = :c").param("c", code).query(String.class).single();
    }

    /** Số sự kiện "n8n giả" đã nhận cho đơn (listener chạy bất đồng bộ sau commit: chờ tối đa 5 giây). */
    long events(String code, String type) throws InterruptedException {
        String event = switch (type) {
            case "OrderPlaced" -> "order.placed";
            case "OrderPaid" -> "order.paid";
            case "OrderPaymentFailed" -> "order.payment_failed";
            default -> type;
        };
        long n = 0;
        for (int i = 0; i < 25; i++) {
            n = N8N.stream().filter(b -> b.contains("\"event\":\"" + event + "\"") && b.contains(code)).count();
            if (n > 0) break;
            Thread.sleep(200);
        }
        Thread.sleep(300); // cho sự kiện trùng (nếu có) kịp tới
        return N8N.stream().filter(b -> b.contains("\"event\":\"" + event + "\"") && b.contains(code)).count();
    }

    static String qs(Map<String, String> m) {
        return m.entrySet().stream().map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    @Test
    void methodsListOnlyConfiguredGateways() throws Exception {
        JsonNode m = call("GET", "/api/v1/payments/methods", null, Map.of()).body();
        List<String> names = new java.util.ArrayList<>();
        m.forEach(n -> names.add(n.get("method").asString()));
        assertThat(names).containsExactly("COD", "MOMO", "ZALOPAY", "BANK_TRANSFER", "CARD");
        assertThat(m.get(3).get("provider").asString()).as("chưa có PayOS: chuyển khoản đối soát tay").isEqualTo("bank");
        assertThat(m.get(4).get("provider").asString()).as("chưa có VNPay: thẻ qua ZaloPay").isEqualTo("zalopay");
    }

    @Test
    void momoPaidViaStatusQueryWhenIpnNeverArrives() throws Exception {
        Res placed = place("MOMO");
        assertThat(placed.status()).isEqualTo(201);
        String code = placed.body().get("code").asString();
        assertThat(placed.body().get("status").asString()).isEqualTo("PENDING_PAYMENT");
        assertThat(events(code, "OrderPlaced")).isEqualTo(1);

        assertThat(call("POST", "/api/v1/payments/" + code + "/checkout", Map.of("phone", "0999999999"), Map.of()).status())
                .as("sai SĐT thì không lộ đơn").isEqualTo(404);
        Res co = call("POST", "/api/v1/payments/" + code + "/checkout", Map.of("phone", PHONE), Map.of());
        assertThat(co.status()).isEqualTo(200);
        assertThat(co.body().get("checkoutUrl").asString()).isEqualTo("https://test-payment.momo.vn/pay/fake");
        assertThat(order(code, "payment_ref")).startsWith(code + "-");

        MOMO_QUERY.set("{\"resultCode\":1000}");
        assertThat(call("GET", "/api/v1/payments/" + code + "/status?phone=" + PHONE, null, Map.of()).body().get("paymentStatus").asString())
                .isEqualTo("UNPAID");

        Thread.sleep(5_100); // tra cứu cổng tối đa mỗi 5 giây / đơn
        MOMO_QUERY.set("{\"resultCode\":0,\"amount\":180000,\"transId\":555}");
        JsonNode st = call("GET", "/api/v1/payments/" + code + "/status?phone=" + PHONE, null, Map.of()).body();
        assertThat(st.get("paymentStatus").asString()).isEqualTo("PAID");
        assertThat(st.get("status").asString()).isEqualTo("CONFIRMED");
        assertThat(events(code, "OrderPaid")).isEqualTo(1);
    }

    @Test
    void momoSignedRedirectFailureIsRecordedOnceThenIpnSuccessConfirms() throws Exception {
        String code = place("MOMO").body().get("code").asString();
        call("POST", "/api/v1/payments/" + code + "/checkout", Map.of("phone", PHONE), Map.of());
        String ref = order(code, "payment_ref");
        Map<String, String> back = new java.util.TreeMap<>(Map.of("partnerCode", "MOMOTEST", "orderId", ref, "requestId", ref,
                "amount", "180000", "orderInfo", "x", "orderType", "momo_wallet", "transId", "0", "resultCode", "1006",
                "message", "Khách hủy", "payType", "qr"));
        back.put("responseTime", "1700000000000");
        back.put("extraData", "");
        back.put("signature", Signatures.hmacSha256("fake-momo-secret", momoRaw(back)));

        Res r1 = call("GET", "/api/v1/payments/momo/return?" + qs(back), null, Map.of());
        assertThat(r1.status()).isEqualTo(200);
        assertThat(r1.body().get("success").asBoolean()).isFalse();
        call("GET", "/api/v1/payments/momo/return?" + qs(back), null, Map.of()); // khách F5
        assertThat(events(code, "OrderPaymentFailed")).as("F5 không bắn lại sang n8n").isEqualTo(1);
        assertThat(order(code, "status")).isEqualTo("PENDING_PAYMENT");

        back.put("amount", "1");
        assertThat(call("GET", "/api/v1/payments/momo/return?" + qs(back), null, Map.of()).status()).as("sửa dữ liệu thì chữ ký sai").isEqualTo(400);

        back.put("amount", "180000");
        back.put("resultCode", "0");
        back.put("transId", "777");
        back.put("message", "Thành công.");
        back.put("signature", Signatures.hmacSha256("fake-momo-secret", momoRaw(back)));
        assertThat(call("POST", "/api/v1/payments/momo/ipn", back, Map.of()).status()).isEqualTo(204);
        assertThat(order(code, "payment_status")).isEqualTo("PAID");
        assertThat(order(code, "status")).isEqualTo("CONFIRMED");
    }

    static String momoRaw(Map<String, String> p) {
        return "accessKey=fake-access&amount=" + p.get("amount") + "&extraData=" + p.get("extraData") + "&message=" + p.get("message")
                + "&orderId=" + p.get("orderId") + "&orderInfo=" + p.get("orderInfo") + "&orderType=" + p.get("orderType")
                + "&partnerCode=" + p.get("partnerCode") + "&payType=" + p.get("payType") + "&requestId=" + p.get("requestId")
                + "&responseTime=" + p.get("responseTime") + "&resultCode=" + p.get("resultCode") + "&transId=" + p.get("transId");
    }

    @Test
    void zalopayCallbackConfirmsAndCustomerCanSwitchMethod() throws Exception {
        String code = place("MOMO").body().get("code").asString();
        // Lần trước MoMo không được: khách đổi sang ZaloPay
        Res co = call("POST", "/api/v1/payments/" + code + "/checkout", Map.of("phone", PHONE, "method", "ZALOPAY"), Map.of());
        assertThat(co.status()).isEqualTo(200);
        assertThat(co.body().get("provider").asString()).isEqualTo("zalopay");
        assertThat(order(code, "payment_method")).isEqualTo("ZALOPAY");
        String ref = order(code, "payment_ref");
        assertThat(ref).contains("_" + code + "_");

        String data = "{\"app_id\":2553,\"app_trans_id\":\"" + ref + "\",\"amount\":180000,\"zp_trans_id\":240001}";
        Res bad = call("POST", "/api/v1/payments/zalopay/callback", Map.of("data", data, "mac", "00ff", "type", 1), Map.of());
        assertThat(bad.body().get("return_code").asInt()).isEqualTo(-1);
        Res ok = call("POST", "/api/v1/payments/zalopay/callback",
                Map.of("data", data, "mac", Signatures.hmacSha256("fake-key2", data), "type", 1), Map.of());
        assertThat(ok.body().get("return_code").asInt()).isEqualTo(1);
        assertThat(order(code, "payment_status")).isEqualTo("PAID");
        assertThat(order(code, "payment_provider")).isEqualTo("zalopay");
        assertThat(call("POST", "/api/v1/payments/" + code + "/checkout", Map.of("phone", PHONE), Map.of()).status())
                .as("đơn đã trả thì không tạo link nữa").isEqualTo(409);
    }

    @Test
    void manualBankTransferShowsVietQrThenAdminConfirms() throws Exception {
        String code = place("BANK_TRANSFER").body().get("code").asString();
        Res co = call("POST", "/api/v1/payments/" + code + "/checkout", Map.of("phone", PHONE), Map.of());
        assertThat(co.status()).isEqualTo(200);
        JsonNode bank = co.body().get("bank");
        assertThat(bank.get("content").asString()).isEqualTo(code);
        assertThat(bank.get("amount").asLong()).isEqualTo(180_000);
        assertThat(bank.get("qrUrl").asString()).startsWith("https://img.vietqr.io/image/970436-0000000000-").contains("amount=180000", "addInfo=" + code);
        assertThat(call("GET", "/api/v1/payments/" + code + "/status?phone=" + PHONE, null, Map.of()).body().get("bank").get("content").asString())
                .isEqualTo(code);

        assertThat(call("POST", "/api/v1/admin/orders/" + code + "/mark-paid", null, Map.of()).status()).isEqualTo(401);
        Res paid = call("POST", "/api/v1/admin/orders/" + code + "/mark-paid", null, admin());
        assertThat(paid.status()).isEqualTo(200);
        assertThat(paid.body().get("paymentStatus").asString()).isEqualTo("PAID");
        assertThat(paid.body().get("status").asString()).isEqualTo("CONFIRMED");
        assertThat(events(code, "OrderPaid")).isEqualTo(1);
        assertThat(call("POST", "/api/v1/admin/orders/" + code + "/mark-paid", null, admin()).status()).isEqualTo(409);
    }

    @Test
    void codOrderCannotBePaidOnlineAndDisabledMethodIsRejected() throws Exception {
        String code = place("COD").body().get("code").asString();
        assertThat(order(code, "status")).isEqualTo("NEW");
        assertThat(call("POST", "/api/v1/payments/" + code + "/checkout", Map.of("phone", PHONE), Map.of()).status()).isEqualTo(409);
        // CARD bật nhờ ZaloPay; thử gửi phương thức không tồn tại -> 400
        assertThat(place("PAYPAL").status()).isEqualTo(400);
    }
}
