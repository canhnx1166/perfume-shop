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
        var cfg = new PaymentProperties.Momo("MOMOTEST", "fake-access", "fake-secret", "https://test-payment.momo.vn", "http://localhost/ipn");
        MomoGateway g = new MomoGateway(cfg, api, DIRECT);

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
