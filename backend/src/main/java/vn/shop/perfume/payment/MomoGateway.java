package vn.shop.perfume.payment;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.PostExchange;

/** MoMo "captureWallet": gọi API tạo giao dịch qua HTTP Interface, chữ ký HMAC-SHA256. */
class MomoGateway implements PaymentGateway {
    /** HTTP Interface: Spring sinh client từ interface này (RestClient bên dưới). */
    interface MomoApi {
        @PostExchange("/v2/gateway/api/create")
        Map<String, Object> create(@RequestBody Map<String, Object> body);
    }

    private final PaymentProperties.Momo cfg;
    private final MomoApi api;
    private final ResilientCall guard;

    MomoGateway(PaymentProperties.Momo cfg, MomoApi api, ResilientCall guard) { this.cfg = cfg; this.api = api; this.guard = guard; }

    @Override public String name() { return "momo"; }

    @Override
    public Checkout createCheckout(CheckoutRequest r) {
        // orderId ở MoMo phải duy nhất mỗi lần tạo: mã đơn + hậu tố thời gian; IPN tách lại bằng dấu '-'
        String orderId = r.orderCode() + "-" + System.currentTimeMillis();
        String info = "Thanh toan don " + r.orderCode();
        String raw = "accessKey=" + cfg.accessKey() + "&amount=" + r.amount() + "&extraData=" + "&ipnUrl=" + cfg.ipnUrl()
                + "&orderId=" + orderId + "&orderInfo=" + info + "&partnerCode=" + cfg.partnerCode()
                + "&redirectUrl=" + r.returnUrl() + "&requestId=" + orderId + "&requestType=captureWallet";
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("partnerCode", cfg.partnerCode());
        body.put("requestId", orderId);
        body.put("amount", r.amount());
        body.put("orderId", orderId);
        body.put("orderInfo", info);
        body.put("redirectUrl", r.returnUrl());
        body.put("ipnUrl", cfg.ipnUrl());
        body.put("requestType", "captureWallet");
        body.put("extraData", "");
        body.put("lang", "vi");
        body.put("signature", Signatures.hmacSha256(cfg.secretKey(), raw));
        Map<String, Object> res = guard.call(() -> api.create(body));
        Object payUrl = res == null ? null : res.get("payUrl");
        if (payUrl == null) throw new GatewayException("MoMo từ chối: " + (res == null ? "không phản hồi" : res.get("message")));
        return new Checkout(name(), payUrl.toString());
    }

    /** Kiểm chữ ký IPN của MoMo. */
    Optional<Confirmation> verify(Map<String, Object> ipn) {
        String raw = "accessKey=" + cfg.accessKey() + "&amount=" + s(ipn, "amount") + "&extraData=" + s(ipn, "extraData")
                + "&message=" + s(ipn, "message") + "&orderId=" + s(ipn, "orderId") + "&orderInfo=" + s(ipn, "orderInfo")
                + "&orderType=" + s(ipn, "orderType") + "&partnerCode=" + s(ipn, "partnerCode") + "&payType=" + s(ipn, "payType")
                + "&requestId=" + s(ipn, "requestId") + "&responseTime=" + s(ipn, "responseTime") + "&resultCode=" + s(ipn, "resultCode")
                + "&transId=" + s(ipn, "transId");
        if (!Signatures.equalsHex(Signatures.hmacSha256(cfg.secretKey(), raw), s(ipn, "signature"))) return Optional.empty();
        String orderId = s(ipn, "orderId");
        String code = orderId.contains("-") ? orderId.substring(0, orderId.indexOf('-')) : orderId;
        return Optional.of(new Confirmation(code, null, Long.parseLong(s(ipn, "amount")), "0".equals(s(ipn, "resultCode")), s(ipn, "transId")));
    }

    private static String s(Map<String, Object> m, String k) { Object v = m.get(k); return v == null ? "" : v.toString(); }
}
