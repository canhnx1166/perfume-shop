package vn.shop.perfume.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import vn.shop.perfume.payment.PaymentGateway.CheckoutRequest;

/** Unit test (không Spring): chữ ký VNPay/MoMo/PayOS và cách phát hiện dữ liệu bị sửa. Khóa ở đây là khóa giả. */
class GatewaySignatureTest {
    static final ResilientCall DIRECT = new ResilientCall() {
        @Override public <T> T call(Supplier<T> call) { return call.get(); }
    };
    static final CheckoutRequest REQ = new CheckoutRequest(42, "PS261205ABCDEF", 450_000, "Don PS261205ABCDEF",
            "http://localhost:3000/thanh-toan/ket-qua", "127.0.0.1");

    @Test
    void vnpayUrlIsSignedAndReturnParamsVerify() {
        VnPayGateway g = new VnPayGateway(new PaymentProperties.VnPay("TESTTMN", "fake-secret", "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html"));
        String url = g.createCheckout(REQ).checkoutUrl();
        assertThat(url).startsWith("https://sandbox.vnpayment.vn/").contains("vnp_Amount=45000000", "vnp_SecureHash=");

        // Mô phỏng VNPay gửi về: giữ tham số đã ký, thêm mã kết quả rồi ký lại bằng cùng secret
        Map<String, String> back = query(url);
        back.remove("vnp_SecureHash");
        back.put("vnp_ResponseCode", "00");
        back.put("vnp_TransactionStatus", "00");
        back.put("vnp_TransactionNo", "14000001");
        back.put("vnp_SecureHash", Signatures.hmacSha512("fake-secret", VnPayGateway.canonical(new java.util.TreeMap<>(back))));

        var ok = g.verify(back).orElseThrow();
        assertThat(back.get("vnp_TxnRef")).as("TxnRef có hậu tố để thanh toán lại được").startsWith("PS261205ABCDEF-");
        assertThat(ok.orderCode()).isEqualTo("PS261205ABCDEF");
        assertThat(ok.amount()).isEqualTo(450_000);
        assertThat(ok.success()).isTrue();

        back.put("vnp_Amount", "100");
        assertThat(g.verify(back)).as("sửa số tiền thì chữ ký sai").isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void momoCreateSendsSignatureAndIpnVerifies() {
        MomoGateway.MomoApi api = mock(MomoGateway.MomoApi.class);
        when(api.create(any())).thenReturn(Map.of("resultCode", 0, "payUrl", "https://test-payment.momo.vn/pay/abc"));
        var cfg = new PaymentProperties.Momo("MOMOTEST", "fake-access", "fake-secret", "https://test-payment.momo.vn");
        MomoGateway g = new MomoGateway(cfg, "http://localhost/ipn", api, DIRECT);

        assertThat(g.createCheckout(REQ).checkoutUrl()).isEqualTo("https://test-payment.momo.vn/pay/abc");
        ArgumentCaptor<Map<String, Object>> body = ArgumentCaptor.forClass(Map.class);
        verify(api).create(body.capture());
        assertThat(body.getValue()).containsEntry("amount", 450_000L).containsKey("signature");
        assertThat((String) body.getValue().get("orderId")).startsWith("PS261205ABCDEF-");

        Map<String, Object> ipn = new LinkedHashMap<>(Map.of("partnerCode", "MOMOTEST", "orderId", body.getValue().get("orderId"),
                "requestId", body.getValue().get("orderId"), "amount", 450000, "orderInfo", "x", "orderType", "momo_wallet",
                "transId", 99, "resultCode", 0, "message", "Thành công.", "payType", "qr"));
        ipn.put("responseTime", 1700000000000L);
        ipn.put("extraData", "");
        String raw = "accessKey=fake-access&amount=450000&extraData=&message=Thành công.&orderId=" + ipn.get("orderId")
                + "&orderInfo=x&orderType=momo_wallet&partnerCode=MOMOTEST&payType=qr&requestId=" + ipn.get("orderId")
                + "&responseTime=1700000000000&resultCode=0&transId=99";
        ipn.put("signature", Signatures.hmacSha256("fake-secret", raw));
        var c = g.verify(ipn).orElseThrow();
        assertThat(c.orderCode()).isEqualTo("PS261205ABCDEF");
        assertThat(c.success()).isTrue();

        ipn.put("amount", 1);
        assertThat(g.verify(ipn)).isEmpty();
    }

    @Test
    void vnpayCardChannelOpensInternationalCardForm() {
        VnPayGateway g = new VnPayGateway(new PaymentProperties.VnPay("TESTTMN", "fake-secret", "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html"));
        var card = new CheckoutRequest(42, "PS261205ABCDEF", 450_000, "x", "http://localhost:3000/thanh-toan/ket-qua", "127.0.0.1", "card");
        assertThat(query(g.createCheckout(card).checkoutUrl())).containsEntry("vnp_BankCode", "INTCARD");
        assertThat(query(g.createCheckout(REQ).checkoutUrl())).doesNotContainKey("vnp_BankCode");
    }

    @Test
    @SuppressWarnings("unchecked")
    void zalopayCreateCallbackAndRedirectSignatures() {
        ZaloPayGateway.ZaloPayApi api = mock(ZaloPayGateway.ZaloPayApi.class);
        when(api.create(any())).thenReturn(Map.of("return_code", 1, "order_url", "https://qcgateway.zalopay.vn/openinapp?order=abc"));
        var cfg = new PaymentProperties.ZaloPay("2553", "fake-key1", "fake-key2", "https://sb-openapi.zalopay.vn");
        var json = tools.jackson.databind.json.JsonMapper.builder().build();
        ZaloPayGateway g = new ZaloPayGateway(cfg, "http://localhost/cb", api, DIRECT, json);

        var co = g.createCheckout(new CheckoutRequest(42, "PS261205ABCDEF", 450_000, "x", "http://localhost:3000/thanh-toan/ket-qua", "127.0.0.1", "card"));
        assertThat(co.checkoutUrl()).startsWith("https://qcgateway.zalopay.vn/");
        assertThat(co.ref()).matches("\\d{6}_PS261205ABCDEF_\\d+");
        ArgumentCaptor<org.springframework.util.MultiValueMap<String, String>> form = ArgumentCaptor.forClass(org.springframework.util.MultiValueMap.class);
        verify(api).create(form.capture());
        var f = form.getValue();
        assertThat(f.getFirst("bank_code")).isEqualTo("CC");
        String macInput = String.join("|", "2553", f.getFirst("app_trans_id"), f.getFirst("app_user"), "450000",
                f.getFirst("app_time"), f.getFirst("embed_data"), f.getFirst("item"));
        assertThat(f.getFirst("mac")).isEqualTo(Signatures.hmacSha256("fake-key1", macInput));
        assertThat(f.getFirst("embed_data")).contains("thanh-toan/ket-qua");

        // Callback: mac = HMAC(key2, data)
        String data = "{\"app_trans_id\":\"" + co.ref() + "\",\"amount\":450000,\"zp_trans_id\":2412080001}";
        var c = g.verifyCallback(Map.of("data", data, "mac", Signatures.hmacSha256("fake-key2", data), "type", 1)).orElseThrow();
        assertThat(c.orderCode()).isEqualTo("PS261205ABCDEF");
        assertThat(c.amount()).isEqualTo(450_000);
        assertThat(c.providerRef()).isEqualTo("2412080001");
        assertThat(g.verifyCallback(Map.of("data", data.replace("450000", "1"), "mac", Signatures.hmacSha256("fake-key2", data)))).isEmpty();

        // Redirect: checksum = HMAC(key2, appid|apptransid|pmcid|bankcode|amount|discountamount|status)
        Map<String, String> ret = new HashMap<>(Map.of("appid", "2553", "apptransid", co.ref(), "pmcid", "36", "bankcode", "CC",
                "amount", "450000", "discountamount", "0", "status", "1"));
        ret.put("checksum", Signatures.hmacSha256("fake-key2", String.join("|", "2553", co.ref(), "36", "CC", "450000", "0", "1")));
        assertThat(g.verifyRedirect(ret).orElseThrow().success()).isTrue();
        ret.put("status", "-49");
        assertThat(g.verifyRedirect(ret)).as("sửa status thì checksum sai").isEmpty();
    }

    @Test
    void payosWebhookVerifiesAgainstDataFields() {
        var g = new PayOsGateway(new PaymentProperties.PayOs("cid", "key", "fake-checksum", "https://api-merchant.payos.vn"),
                mock(PayOsGateway.PayOsApi.class), DIRECT);
        long orderCode = 42 * PayOsGateway.ATTEMPT_RANGE + 123;
        Map<String, Object> data = new HashMap<>(Map.of("orderCode", orderCode, "amount", 450000, "code", "00",
                "desc", "success", "reference", "FT123", "currency", "VND"));
        data.put("counterAccountName", null);
        String raw = "amount=450000&code=00&counterAccountName=&currency=VND&desc=success&orderCode=" + orderCode + "&reference=FT123";
        Map<String, Object> hook = Map.of("code", "00", "success", true, "data", data, "signature", Signatures.hmacSha256("fake-checksum", raw));

        var c = g.verify(hook).orElseThrow();
        assertThat(c.orderId()).isEqualTo(42L);
        assertThat(c.amount()).isEqualTo(450_000);
        assertThat(g.verify(Map.of("data", data, "signature", "00ff"))).isEmpty();
    }

    static Map<String, String> query(String url) {
        Map<String, String> m = new HashMap<>();
        for (String kv : URI.create(url).getRawQuery().split("&")) {
            int i = kv.indexOf('=');
            m.put(URLDecoder.decode(kv.substring(0, i), StandardCharsets.US_ASCII), URLDecoder.decode(kv.substring(i + 1), StandardCharsets.US_ASCII));
        }
        return m;
    }
}
