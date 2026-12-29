package vn.shop.perfume.payment;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.PostExchange;

/** PayOS (VietQR): tạo link thanh toán qua HTTP Interface; webhook ký HMAC-SHA256 trên trường data. */
class PayOsGateway implements PaymentGateway {
    interface PayOsApi {
        @PostExchange("/v2/payment-requests")
        Map<String, Object> createPaymentLink(@RequestBody Map<String, Object> body);

        @GetExchange("/v2/payment-requests/{id}")
        Map<String, Object> get(@PathVariable("id") String id);
    }

    /** orderCode của PayOS là số và phải duy nhất mỗi link: id đơn * 100000 + hậu tố thời gian. */
    static final long ATTEMPT_RANGE = 100_000L;

    private final PaymentProperties.PayOs cfg;
    private final PayOsApi api;
    private final ResilientCall guard;

    PayOsGateway(PaymentProperties.PayOs cfg, PayOsApi api, ResilientCall guard) { this.cfg = cfg; this.api = api; this.guard = guard; }

    @Override public String name() { return "payos"; }

    @Override
    @SuppressWarnings("unchecked")
    public Checkout createCheckout(CheckoutRequest r) {
        long orderCode = r.orderId() * ATTEMPT_RANGE + (System.currentTimeMillis() / 1000) % ATTEMPT_RANGE;
        String description = r.orderCode().length() > 25 ? r.orderCode().substring(0, 25) : r.orderCode();
        String raw = "amount=" + r.amount() + "&cancelUrl=" + r.returnUrl() + "&description=" + description
                + "&orderCode=" + orderCode + "&returnUrl=" + r.returnUrl();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("orderCode", orderCode);
        body.put("amount", r.amount());
        body.put("description", description);
        body.put("cancelUrl", r.returnUrl());
        body.put("returnUrl", r.returnUrl());
        body.put("signature", Signatures.hmacSha256(cfg.checksumKey(), raw));
        Map<String, Object> res = guard.call(() -> api.createPaymentLink(body));
        if (res == null || !"00".equals(String.valueOf(res.get("code"))) || !(res.get("data") instanceof Map<?, ?> data)) {
            throw new GatewayException("PayOS từ chối: " + (res == null ? "không phản hồi" : res.get("desc")));
        }
        return new Checkout(name(), String.valueOf(((Map<String, Object>) data).get("checkoutUrl")), String.valueOf(orderCode));
    }

    /** Kiểm chữ ký webhook: sắp xếp các khóa của data, nối key=value bằng &, null thành chuỗi rỗng. */
    Optional<Confirmation> verify(Map<String, Object> webhook) {
        if (!(webhook.get("data") instanceof Map<?, ?> data)) return Optional.empty();
        Map<String, String> sorted = new TreeMap<>();
        data.forEach((k, v) -> sorted.put(String.valueOf(k), v == null || "null".equals(String.valueOf(v)) ? "" : String.valueOf(v)));
        String raw = sorted.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining("&"));
        Object sig = webhook.get("signature");
        if (!Signatures.equalsHex(Signatures.hmacSha256(cfg.checksumKey(), raw), sig == null ? null : sig.toString())) return Optional.empty();
        long orderCode = Long.parseLong(sorted.getOrDefault("orderCode", "0"));
        boolean ok = "00".equals(sorted.get("code"));
        return Optional.of(new Confirmation(null, orderCode / ATTEMPT_RANGE, Long.parseLong(sorted.getOrDefault("amount", "0")), ok, sorted.get("reference")));
    }

    /** Tra cứu link: data.status PAID / CANCELLED / EXPIRED (kết thúc) hoặc PENDING, PROCESSING (chưa xong). */
    @Override
    @SuppressWarnings("unchecked")
    public Optional<Confirmation> query(String ref, long orderId) {
        Map<String, Object> res = guard.call(() -> api.get(ref));
        if (res == null || !"00".equals(String.valueOf(res.get("code"))) || !(res.get("data") instanceof Map<?, ?> d)) return Optional.empty();
        Map<String, Object> data = (Map<String, Object>) d;
        String status = String.valueOf(data.get("status"));
        if (!status.equals("PAID") && !status.equals("CANCELLED") && !status.equals("EXPIRED")) return Optional.empty();
        long paid = data.get("amountPaid") == null ? 0 : Long.parseLong(data.get("amountPaid").toString());
        return Optional.of(new Confirmation(null, orderId, paid, status.equals("PAID"), ref));
    }
}
