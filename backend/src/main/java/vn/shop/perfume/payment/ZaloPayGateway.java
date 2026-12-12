package vn.shop.perfume.payment;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.PostExchange;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * ZaloPay Payment Gateway (API v2, form-urlencoded). Ký request bằng key1, kiểm callback/redirect bằng key2.
 * app_trans_id = yyMMdd_<mã đơn>_<hậu tố>: ZaloPay bắt buộc tiền tố ngày (giờ VN) và duy nhất mỗi lần tạo.
 * Thanh toán thẻ: bank_code=CC mở thẳng form thẻ; để trống thì ZaloPay cho khách chọn ví/ATM/thẻ.
 */
class ZaloPayGateway implements PaymentGateway {
    interface ZaloPayApi {
        @PostExchange(url = "/v2/create", contentType = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
        Map<String, Object> create(@RequestBody MultiValueMap<String, String> form);

        @PostExchange(url = "/v2/query", contentType = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
        Map<String, Object> query(@RequestBody MultiValueMap<String, String> form);
    }

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyMMdd");
    private final PaymentProperties.ZaloPay cfg;
    private final String callbackUrl;
    private final ZaloPayApi api;
    private final ResilientCall guard;
    private final JsonMapper json;

    ZaloPayGateway(PaymentProperties.ZaloPay cfg, String callbackUrl, ZaloPayApi api, ResilientCall guard, JsonMapper json) {
        this.cfg = cfg; this.callbackUrl = callbackUrl; this.api = api; this.guard = guard; this.json = json;
    }

    @Override public String name() { return "zalopay"; }

    @Override
    public Checkout createCheckout(CheckoutRequest r) {
        ZonedDateTime now = ZonedDateTime.now(VN);
        String transId = DAY.format(now) + "_" + r.orderCode() + "_" + (System.currentTimeMillis() % 1_000_000);
        String appTime = String.valueOf(System.currentTimeMillis());
        String amount = String.valueOf(r.amount());
        String embed = json.writeValueAsString(Map.of("redirecturl", r.returnUrl()));
        String item = "[]";
        String appUser = "perfume-shop";
        MultiValueMap<String, String> f = new LinkedMultiValueMap<>();
        f.add("app_id", cfg.appId());
        f.add("app_user", appUser);
        f.add("app_trans_id", transId);
        f.add("app_time", appTime);
        f.add("amount", amount);
        f.add("item", item);
        f.add("embed_data", embed);
        f.add("description", "Huong Luu - Thanh toan don " + r.orderCode());
        f.add("bank_code", r.card() ? "CC" : "");
        f.add("callback_url", callbackUrl);
        f.add("expire_duration_seconds", "1800");
        f.add("mac", Signatures.hmacSha256(cfg.key1(), String.join("|", cfg.appId(), transId, appUser, amount, appTime, embed, item)));
        Map<String, Object> res = guard.call(() -> api.create(f));
        if (res == null || !"1".equals(String.valueOf(res.get("return_code"))) || res.get("order_url") == null) {
            throw new GatewayException("ZaloPay từ chối: " + (res == null ? "không phản hồi"
                    : res.get("return_message") + " " + res.getOrDefault("sub_return_message", "")).trim());
        }
        return new Checkout(name(), res.get("order_url").toString(), transId);
    }

    /** Callback server-to-server: {data: "<json>", mac: HMAC(key2, data)}. */
    Optional<Confirmation> verifyCallback(Map<String, Object> body) {
        Object data = body.get("data");
        Object mac = body.get("mac");
        if (data == null || !Signatures.equalsHex(Signatures.hmacSha256(cfg.key2(), data.toString()), mac == null ? null : mac.toString())) {
            return Optional.empty();
        }
        JsonNode d = json.readTree(data.toString());
        String transId = d.path("app_trans_id").asString();
        // Callback chỉ được gửi khi giao dịch thành công
        return Optional.of(new Confirmation(codeOf(transId), null, d.path("amount").asLong(), true, d.path("zp_trans_id").asString()));
    }

    /** Redirect về trang kết quả: checksum = HMAC(key2, appid|apptransid|pmcid|bankcode|amount|discountamount|status). */
    Optional<Confirmation> verifyRedirect(Map<String, String> p) {
        String raw = String.join("|", v(p, "appid"), v(p, "apptransid"), v(p, "pmcid"), v(p, "bankcode"), v(p, "amount"),
                v(p, "discountamount"), v(p, "status"));
        if (!Signatures.equalsHex(Signatures.hmacSha256(cfg.key2(), raw), p.get("checksum"))) return Optional.empty();
        long amount = v(p, "amount").isEmpty() ? 0 : Long.parseLong(v(p, "amount"));
        return Optional.of(new Confirmation(codeOf(v(p, "apptransid")), null, amount, "1".equals(v(p, "status")), null));
    }

    /** return_code: 1 thành công, 2 thất bại, 3 chưa thanh toán / đang xử lý. */
    @Override
    public Optional<Confirmation> query(String ref, long orderId) {
        MultiValueMap<String, String> f = new LinkedMultiValueMap<>();
        f.add("app_id", cfg.appId());
        f.add("app_trans_id", ref);
        f.add("mac", Signatures.hmacSha256(cfg.key1(), String.join("|", cfg.appId(), ref, cfg.key1())));
        Map<String, Object> res = guard.call(() -> api.query(f));
        String code = res == null ? "" : String.valueOf(res.get("return_code"));
        if (!code.equals("1") && !code.equals("2")) return Optional.empty();
        long amount = res.get("amount") == null ? 0 : Long.parseLong(res.get("amount").toString());
        Object zp = res.get("zp_trans_id");
        return Optional.of(new Confirmation(codeOf(ref), null, amount, code.equals("1"), zp == null ? null : zp.toString()));
    }

    /** yyMMdd_<mã đơn>_<hậu tố> -> mã đơn. */
    static String codeOf(String appTransId) {
        String[] parts = appTransId == null ? new String[0] : appTransId.split("_");
        return parts.length >= 2 ? parts[1] : appTransId;
    }

    private static String v(Map<String, String> m, String k) { String x = m.get(k); return x == null ? "" : x; }
}
