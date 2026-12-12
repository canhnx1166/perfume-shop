package vn.shop.perfume.payment;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.PostExchange;

/**
 * MoMo "captureWallet" (API v2): tạo giao dịch qua HTTP Interface, chữ ký HMAC-SHA256.
 * Redirect về trang kết quả và IPN cùng bộ tham số + cùng cách ký, nên dùng chung verify().
 */
class MomoGateway implements PaymentGateway {
    /** HTTP Interface: Spring sinh client từ interface này (RestClient bên dưới). */
    interface MomoApi {
        @PostExchange("/v2/gateway/api/create")
        Map<String, Object> create(@RequestBody Map<String, Object> body);

        @PostExchange("/v2/gateway/api/query")
        Map<String, Object> query(@RequestBody Map<String, Object> body);
    }

    private final PaymentProperties.Momo cfg;
    private final String ipnUrl;
    private final MomoApi api;
    private final ResilientCall guard;

    MomoGateway(PaymentProperties.Momo cfg, String ipnUrl, MomoApi api, ResilientCall guard) {
        this.cfg = cfg; this.ipnUrl = ipnUrl; this.api = api; this.guard = guard;
    }

    @Override public String name() { return "momo"; }

    @Override
    public Checkout createCheckout(CheckoutRequest r) {
        // orderId ở MoMo phải duy nhất mỗi lần tạo: mã đơn + hậu tố thời gian; IPN tách lại bằng dấu '-'
        String orderId = r.orderCode() + "-" + System.currentTimeMillis();
        String info = "Thanh toan don " + r.orderCode();
        String raw = "accessKey=" + cfg.accessKey() + "&amount=" + r.amount() + "&extraData=" + "&ipnUrl=" + ipnUrl
                + "&orderId=" + orderId + "&orderInfo=" + info + "&partnerCode=" + cfg.partnerCode()
                + "&redirectUrl=" + r.returnUrl() + "&requestId=" + orderId + "&requestType=captureWallet";
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("partnerCode", cfg.partnerCode());
        body.put("requestId", orderId);
        body.put("amount", r.amount());
        body.put("orderId", orderId);
        body.put("orderInfo", info);
        body.put("redirectUrl", r.returnUrl());
        body.put("ipnUrl", ipnUrl);
        body.put("requestType", "captureWallet");
        body.put("extraData", "");
        body.put("lang", "vi");
        body.put("signature", Signatures.hmacSha256(cfg.secretKey(), raw));
        Map<String, Object> res = guard.call(() -> api.create(body));
        Object payUrl = res == null ? null : res.get("payUrl");
        if (payUrl == null) throw new GatewayException("MoMo từ chối: " + (res == null ? "không phản hồi" : res.get("message")));
        return new Checkout(name(), payUrl.toString(), orderId);
    }

    /** Kiểm chữ ký IPN / tham số redirect của MoMo. */
    Optional<Confirmation> verify(Map<String, ?> ipn) {
        String raw = "accessKey=" + cfg.accessKey() + "&amount=" + s(ipn, "amount") + "&extraData=" + s(ipn, "extraData")
                + "&message=" + s(ipn, "message") + "&orderId=" + s(ipn, "orderId") + "&orderInfo=" + s(ipn, "orderInfo")
                + "&orderType=" + s(ipn, "orderType") + "&partnerCode=" + s(ipn, "partnerCode") + "&payType=" + s(ipn, "payType")
                + "&requestId=" + s(ipn, "requestId") + "&responseTime=" + s(ipn, "responseTime") + "&resultCode=" + s(ipn, "resultCode")
                + "&transId=" + s(ipn, "transId");
        if (!Signatures.equalsHex(Signatures.hmacSha256(cfg.secretKey(), raw), s(ipn, "signature"))) return Optional.empty();
        return Optional.of(new Confirmation(PaymentGateway.orderCodeOf(s(ipn, "orderId"), '-'), null,
                Long.parseLong(s(ipn, "amount")), "0".equals(s(ipn, "resultCode")), s(ipn, "transId")));
    }

    /** resultCode: 0 thành công; 1000 vừa khởi tạo / chờ khách xác nhận; 7000, 7002, 9000 đang xử lý; còn lại là thất bại. */
    @Override
    public Optional<Confirmation> query(String ref, long orderId) {
        String raw = "accessKey=" + cfg.accessKey() + "&orderId=" + ref + "&partnerCode=" + cfg.partnerCode() + "&requestId=" + ref;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("partnerCode", cfg.partnerCode());
        body.put("requestId", ref);
        body.put("orderId", ref);
        body.put("lang", "vi");
        body.put("signature", Signatures.hmacSha256(cfg.secretKey(), raw));
        Map<String, Object> res = guard.call(() -> api.query(body));
        if (res == null) return Optional.empty();
        String code = s(res, "resultCode");
        if (code.equals("1000") || code.equals("7000") || code.equals("7002") || code.equals("9000") || code.isEmpty()) return Optional.empty();
        long amount = s(res, "amount").isEmpty() ? 0 : Long.parseLong(s(res, "amount"));
        return Optional.of(new Confirmation(PaymentGateway.orderCodeOf(ref, '-'), null, amount, "0".equals(code), s(res, "transId")));
    }

    private static String s(Map<String, ?> m, String k) { Object v = m.get(k); return v == null ? "" : v.toString(); }
}
