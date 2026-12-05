package vn.shop.perfume.payment;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotBlank;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.shop.perfume.order.OrderService;
import vn.shop.perfume.payment.PaymentGateway.Checkout;
import vn.shop.perfume.payment.PaymentGateway.CheckoutRequest;
import vn.shop.perfume.payment.PaymentGateway.Confirmation;
import vn.shop.perfume.shared.ApiException;

/**
 * Thanh toán online. Khi app.payment.provider=none (mặc định) chỉ có COD: checkout trả 503 ProblemDetail.
 * Callback/IPN chỉ tin dữ liệu sau khi kiểm chữ ký; xác nhận đơn là idempotent (cổng có thể gửi lại nhiều lần).
 */
@RestController
@RequestMapping("/api/v1/payments")
@Tag(name = "Thanh toán online")
class PaymentController {
    private static final Logger log = LoggerFactory.getLogger(PaymentController.class);
    private final PaymentProperties props;
    private final ObjectProvider<PaymentGateway> gateways;
    private final ObjectProvider<VnPayGateway> vnpay;
    private final ObjectProvider<MomoGateway> momo;
    private final ObjectProvider<PayOsGateway> payos;
    private final OrderService orders;

    PaymentController(PaymentProperties props, ObjectProvider<PaymentGateway> gateways, ObjectProvider<VnPayGateway> vnpay,
                      ObjectProvider<MomoGateway> momo, ObjectProvider<PayOsGateway> payos, OrderService orders) {
        this.props = props; this.gateways = gateways; this.vnpay = vnpay; this.momo = momo; this.payos = payos; this.orders = orders;
    }

    record ProviderInfo(String provider, boolean enabled) {}

    record CheckoutBody(@NotBlank String phone) {}

    @GetMapping("/provider")
    @Operation(summary = "Cổng thanh toán online đang bật (none = chỉ COD)")
    ProviderInfo provider() {
        return gateways.orderedStream().findFirst().map(g -> new ProviderInfo(g.name(), true)).orElse(new ProviderInfo("none", false));
    }

    @PostMapping("/{code}/checkout")
    @Operation(summary = "Tạo phiên thanh toán cho đơn (khách vãng lai xác thực bằng SĐT đặt hàng)")
    Checkout checkout(@PathVariable String code, @RequestBody CheckoutBody body, HttpServletRequest req) {
        PaymentGateway gateway = gateways.orderedStream().findFirst().orElseThrow(() ->
                new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Thanh toán online chưa bật", "Cửa hàng hiện chỉ nhận COD"));
        var target = orders.paymentTarget(code, body.phone());
        try {
            return gateway.createCheckout(new CheckoutRequest(target.id(), target.code(), target.amount(),
                    "Don " + target.code(), props.returnUrl(), req.getRemoteAddr()));
        } catch (GatewayUnavailableException e) {
            log.warn("Tạo thanh toán {} cho đơn {}: mạch đang mở, không gọi cổng", gateway.name(), target.code());
            throw ApiException.unavailable("Cổng thanh toán tạm ngưng", e.getMessage(), e.retryAfterSeconds());
        } catch (GatewayException e) {
            log.warn("Tạo thanh toán {} cho đơn {} lỗi: {}", gateway.name(), target.code(), e.getMessage());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Cổng thanh toán lỗi", e.getMessage());
        }
    }

    // ---------- VNPay ----------

    @GetMapping("/vnpay/return")
    @Operation(summary = "VNPay chuyển trình duyệt về: kiểm chữ ký, trả kết quả cho trang kết quả thanh toán")
    Map<String, Object> vnpayReturn(@RequestParam Map<String, String> params) {
        Confirmation c = vnpay().verify(params).orElseThrow(() -> ApiException.badRequest("Chữ ký VNPay không hợp lệ"));
        if (c.success()) confirm(c, "vnpay");
        return Map.of("orderCode", c.orderCode(), "success", c.success());
    }

    @GetMapping("/vnpay/ipn")
    @Operation(summary = "IPN của VNPay (server tới server)")
    Map<String, String> vnpayIpn(@RequestParam Map<String, String> params) {
        Optional<Confirmation> c = vnpay().verify(params);
        if (c.isEmpty()) return Map.of("RspCode", "97", "Message", "Invalid signature");
        if (!c.get().success()) return Map.of("RspCode", "00", "Message", "Confirm Success");
        try {
            return orders.markPaid(c.get().orderCode(), c.get().amount(), "vnpay", c.get().providerRef())
                    ? Map.of("RspCode", "00", "Message", "Confirm Success")
                    : Map.of("RspCode", "02", "Message", "Order already confirmed");
        } catch (ApiException e) {
            return switch (e.status()) {
                case NOT_FOUND -> Map.of("RspCode", "01", "Message", "Order not found");
                case UNPROCESSABLE_CONTENT -> Map.of("RspCode", "04", "Message", "Invalid amount");
                default -> Map.of("RspCode", "99", "Message", "Unknown error");
            };
        }
    }

    // ---------- MoMo ----------

    @PostMapping("/momo/ipn")
    @Operation(summary = "IPN của MoMo")
    ResponseEntity<Void> momoIpn(@RequestBody Map<String, Object> body) {
        MomoGateway g = momo.getIfAvailable();
        if (g == null) return ResponseEntity.notFound().build();
        Confirmation c = g.verify(body).orElseThrow(() -> ApiException.badRequest("Chữ ký MoMo không hợp lệ"));
        if (c.success()) confirm(c, "momo");
        return ResponseEntity.noContent().build();
    }

    // ---------- PayOS ----------

    @PostMapping("/payos/webhook")
    @Operation(summary = "Webhook của PayOS")
    Map<String, Object> payosWebhook(@RequestBody Map<String, Object> body) {
        PayOsGateway g = payos.getIfAvailable();
        if (g == null) throw ApiException.notFound("Cổng PayOS chưa bật");
        Confirmation c = g.verify(body).orElseThrow(() -> ApiException.badRequest("Chữ ký PayOS không hợp lệ"));
        if (c.success()) {
            // PayOS gửi webhook thử khi đăng ký URL (orderCode không thuộc đơn nào): trả success để đăng ký được
            orders.codeOf(c.orderId()).ifPresentOrElse(
                    code -> confirm(new Confirmation(code, c.orderId(), c.amount(), true, c.providerRef()), "payos"),
                    () -> log.info("PayOS webhook cho orderCode không có đơn tương ứng (có thể là webhook thử)"));
        }
        return Map.of("success", true);
    }

    private VnPayGateway vnpay() {
        VnPayGateway g = vnpay.getIfAvailable();
        if (g == null) throw ApiException.notFound("Cổng VNPay chưa bật");
        return g;
    }

    private void confirm(Confirmation c, String provider) {
        if (orders.markPaid(c.orderCode(), c.amount(), provider, c.providerRef())) {
            log.info("Đơn {} đã thanh toán qua {} ({})", c.orderCode(), provider, c.providerRef());
        }
    }
}
