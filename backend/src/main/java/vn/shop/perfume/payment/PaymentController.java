package vn.shop.perfume.payment;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.shop.perfume.order.OrderService;
import vn.shop.perfume.order.OrderService.PaymentTarget;
import vn.shop.perfume.order.OrderStatus;
import vn.shop.perfume.order.PaymentMethod;
import vn.shop.perfume.order.PaymentStatus;
import vn.shop.perfume.payment.PaymentGateway.Checkout;
import vn.shop.perfume.payment.PaymentGateway.CheckoutRequest;
import vn.shop.perfume.payment.PaymentGateway.Confirmation;
import vn.shop.perfume.shared.ApiException;

/**
 * Thanh toán online: MoMo, ZaloPay, thẻ (VNPay / ZaloPay), chuyển khoản (PayOS hoặc VietQR + admin xác nhận).
 * Luồng: đặt đơn (PENDING_PAYMENT) -> POST checkout lấy link -> khách trả ở cổng -> cổng redirect về
 * /thanh-toan/ket-qua (trang gọi .../{cổng}/return để kiểm chữ ký) và gọi IPN server-to-server -> đơn PAID + CONFIRMED.
 * Mọi dữ liệu từ cổng chỉ được tin sau khi kiểm chữ ký; xác nhận đơn idempotent (cổng gửi lại nhiều lần).
 */
@RestController
@RequestMapping("/api/v1/payments")
@Tag(name = "Thanh toán online")
class PaymentController {
    private static final Logger log = LoggerFactory.getLogger(PaymentController.class);
    /** Trang kết quả hỏi trạng thái vài giây một lần; chỉ gọi tra cứu ở cổng tối đa mỗi 5 giây / đơn. */
    private static final long QUERY_EVERY_MS = 5_000;

    private final PaymentProperties props;
    private final PaymentRouter router;
    private final OrderService orders;
    private final Map<String, Long> lastQuery = new ConcurrentHashMap<>();

    PaymentController(PaymentProperties props, PaymentRouter router, OrderService orders) {
        this.props = props; this.router = router; this.orders = orders;
    }

    // ---------- Cho trang thanh toán / trang kết quả ----------

    record MethodInfo(PaymentMethod method, String label, String description, String provider) {}

    @GetMapping("/methods")
    @Operation(summary = "Các phương thức thanh toán đang bật (COD luôn có; phương thức khác chỉ khi đủ khóa cổng)")
    List<MethodInfo> methods() {
        List<MethodInfo> out = new ArrayList<>();
        out.add(new MethodInfo(PaymentMethod.COD, "Thanh toán khi nhận hàng (COD)", "Kiểm tra hàng rồi trả tiền mặt cho shipper", null));
        router.gatewayFor(PaymentMethod.MOMO).ifPresent(g ->
                out.add(new MethodInfo(PaymentMethod.MOMO, "Ví MoMo", "Quét mã hoặc mở app MoMo để thanh toán", g.name())));
        router.gatewayFor(PaymentMethod.ZALOPAY).ifPresent(g ->
                out.add(new MethodInfo(PaymentMethod.ZALOPAY, "ZaloPay", "Ví ZaloPay, thẻ ATM hoặc tài khoản ngân hàng liên kết", g.name())));
        if (router.enabled(PaymentMethod.BANK_TRANSFER)) {
            boolean auto = router.gatewayFor(PaymentMethod.BANK_TRANSFER).isPresent();
            out.add(new MethodInfo(PaymentMethod.BANK_TRANSFER, "Chuyển khoản ngân hàng (VietQR)",
                    auto ? "Quét mã VietQR bằng app ngân hàng, đơn tự xác nhận khi tiền về"
                         : "Quét mã VietQR bằng app ngân hàng, shop xác nhận khi nhận được tiền",
                    auto ? "payos" : PaymentRouter.MANUAL_BANK));
        }
        router.gatewayFor(PaymentMethod.CARD).ifPresent(g ->
                out.add(new MethodInfo(PaymentMethod.CARD, "Thẻ tín dụng / ghi nợ", "Visa, Mastercard, JCB (qua " +
                        (g.name().equals("vnpay") ? "VNPay" : "ZaloPay") + ")", g.name())));
        return out;
    }

    /** phone: SĐT đặt hàng (khách vãng lai); chủ đơn đã đăng nhập có thể bỏ trống. */
    record CheckoutBody(String phone, PaymentMethod method) {}

    /** Chuyển khoản đối soát tay: thông tin để khách chuyển đúng số tiền + nội dung. */
    record BankTransfer(String bankName, String bin, String accountNo, String accountName, long amount, String content, String qrUrl) {}

    record CheckoutResponse(String orderCode, PaymentMethod method, String provider, String checkoutUrl, BankTransfer bank) {}

    @PostMapping("/{code}/checkout")
    @Operation(summary = "Tạo phiên thanh toán cho đơn chờ thanh toán (khách vãng lai xác thực bằng SĐT đặt hàng); "
            + "method để đổi sang phương thức trả trước khác khi lần trước không thành")
    CheckoutResponse checkout(@PathVariable String code, @Valid @RequestBody CheckoutBody body, HttpServletRequest req) {
        if (body.method() == PaymentMethod.COD) throw ApiException.badRequest("COD không cần thanh toán online");
        PaymentTarget target = orders.paymentTarget(code, body.phone(), body.method());
        if (router.manualBank(target.method())) {
            orders.recordPaymentAttempt(target.code(), PaymentRouter.MANUAL_BANK, target.code());
            return new CheckoutResponse(target.code(), target.method(), PaymentRouter.MANUAL_BANK, null, bankInfo(target));
        }
        PaymentGateway gateway = router.gatewayFor(target.method()).orElseThrow(() ->
                new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Phương thức thanh toán chưa bật",
                        "Cửa hàng hiện chưa nhận " + target.method() + ", vui lòng chọn phương thức khác"));
        try {
            Checkout c = gateway.createCheckout(new CheckoutRequest(target.id(), target.code(), target.amount(),
                    "Don " + target.code(), props.returnUrl(), clientIp(req), target.method() == PaymentMethod.CARD ? "card" : null));
            orders.recordPaymentAttempt(target.code(), c.provider(), c.ref());
            return new CheckoutResponse(target.code(), target.method(), c.provider(), c.checkoutUrl(), null);
        } catch (GatewayUnavailableException e) {
            log.warn("Tạo thanh toán {} cho đơn {}: mạch đang mở, không gọi cổng", gateway.name(), target.code());
            throw ApiException.unavailable("Cổng thanh toán tạm ngưng", e.getMessage(), e.retryAfterSeconds());
        } catch (GatewayException e) {
            log.warn("Tạo thanh toán {} cho đơn {} lỗi: {}{}", gateway.name(), target.code(), e.getMessage(),
                    e.getCause() == null ? "" : " (" + e.getCause() + ")");
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Cổng thanh toán lỗi", e.getMessage());
        }
    }

    record PaymentState(String orderCode, PaymentMethod method, OrderStatus status, PaymentStatus paymentStatus,
                        long total, String provider, BankTransfer bank) {}

    @GetMapping("/{code}/status")
    @Operation(summary = "Trạng thái thanh toán của đơn cho trang kết quả. Đơn chưa trả thì hỏi lại cổng "
            + "(phòng khi IPN không tới, VD chạy localhost)")
    PaymentState status(@PathVariable String code, @RequestParam(required = false) String phone) {
        PaymentTarget t = orders.paymentState(code, phone);
        if (t.paymentStatus() == PaymentStatus.UNPAID && t.status() == OrderStatus.PENDING_PAYMENT && t.ref() != null) {
            t = syncWithGateway(t);
        }
        BankTransfer bank = t.paymentStatus() == PaymentStatus.UNPAID && PaymentRouter.MANUAL_BANK.equals(t.provider())
                && props.bank() != null && props.bank().configured() ? bankInfo(t) : null;
        return new PaymentState(t.code(), t.method(), t.status(), t.paymentStatus(), t.amount(), t.provider(), bank);
    }

    private PaymentTarget syncWithGateway(PaymentTarget t) {
        Optional<PaymentGateway> g = router.byName(t.provider());
        if (g.isEmpty()) return t;
        long now = System.currentTimeMillis();
        Long last = lastQuery.get(t.code());
        if (last != null && now - last < QUERY_EVERY_MS) return t;
        lastQuery.put(t.code(), now);
        if (lastQuery.size() > 10_000) lastQuery.clear();
        try {
            Optional<Confirmation> c = g.get().query(t.ref(), t.id());
            if (c.isEmpty()) return t;
            if (c.get().success()) {
                confirm(new Confirmation(t.code(), t.id(), c.get().amount(), true, c.get().providerRef()), g.get().name());
            } else {
                orders.paymentFailed(t.code(), g.get().name(), t.ref(), "cổng báo giao dịch không thành / hết hạn");
            }
            return orders.paymentStateByCode(t.code()).orElse(t);
        } catch (GatewayException e) {
            log.info("Tra cứu {} đơn {} lỗi: {}", g.get().name(), t.code(), e.getMessage());
            return t;
        }
    }

    private BankTransfer bankInfo(PaymentTarget t) {
        PaymentProperties.Bank b = props.bank();
        // Nội dung chuyển khoản = mã đơn (không dấu, không cách) để shop đối chiếu sao kê
        String qr = "https://img.vietqr.io/image/" + b.bin() + "-" + b.accountNo() + "-compact2.png?amount=" + t.amount()
                + "&addInfo=" + enc(t.code()) + "&accountName=" + enc(b.accountName());
        return new BankTransfer(b.bankName(), b.bin(), b.accountNo(), b.accountName(), t.amount(), t.code(), qr);
    }

    // ---------- Cổng chuyển trình duyệt về: trang kết quả gửi lại tham số để kiểm chữ ký ----------

    record ReturnResult(String orderCode, boolean success) {}

    @GetMapping("/vnpay/return")
    @Operation(summary = "VNPay chuyển trình duyệt về: kiểm chữ ký, trả kết quả cho trang kết quả thanh toán")
    ReturnResult vnpayReturn(@RequestParam Map<String, String> params) {
        VnPayGateway g = require(router.vnpay(), "VNPay");
        return handleReturn(g.verify(params).orElseThrow(() -> ApiException.badRequest("Chữ ký VNPay không hợp lệ")),
                "vnpay", params.get("vnp_TxnRef"), "mã " + params.get("vnp_ResponseCode"));
    }

    @GetMapping("/momo/return")
    @Operation(summary = "MoMo chuyển trình duyệt về (redirectUrl): kiểm chữ ký như IPN")
    ReturnResult momoReturn(@RequestParam Map<String, String> params) {
        MomoGateway g = require(router.momo(), "MoMo");
        return handleReturn(g.verify(params).orElseThrow(() -> ApiException.badRequest("Chữ ký MoMo không hợp lệ")),
                "momo", params.get("orderId"), params.get("message"));
    }

    @GetMapping("/zalopay/return")
    @Operation(summary = "ZaloPay chuyển trình duyệt về: kiểm checksum bằng key2")
    ReturnResult zalopayReturn(@RequestParam Map<String, String> params) {
        ZaloPayGateway g = require(router.zalopay(), "ZaloPay");
        Confirmation c = g.verifyRedirect(params).orElseThrow(() -> ApiException.badRequest("Checksum ZaloPay không hợp lệ"));
        if (c.success()) {
            // Redirect của ZaloPay không có mã giao dịch: hỏi lại cổng để lấy zp_trans_id và số tiền chắc chắn
            Optional<Confirmation> q = safeQuery(g, params.get("apptransid"), 0);
            if (q.isPresent() && q.get().success()) c = q.get();
        }
        return handleReturn(c, "zalopay", params.get("apptransid"), "status " + params.get("status"));
    }

    @GetMapping("/payos/return")
    @Operation(summary = "PayOS chuyển trình duyệt về: tham số KHÔNG có chữ ký nên chỉ dùng để hỏi lại PayOS")
    ReturnResult payosReturn(@RequestParam long orderCode) {
        PayOsGateway g = require(router.payos(), "PayOS");
        long orderId = orderCode / PayOsGateway.ATTEMPT_RANGE;
        String code = orders.codeOf(orderId).orElseThrow(() -> ApiException.notFound("Đơn"));
        Optional<Confirmation> c = safeQuery(g, String.valueOf(orderCode), orderId);
        if (c.isEmpty()) return new ReturnResult(code, false);
        return handleReturn(new Confirmation(code, orderId, c.get().amount(), c.get().success(), c.get().providerRef()),
                "payos", String.valueOf(orderCode), "PayOS báo hủy / hết hạn");
    }

    private ReturnResult handleReturn(Confirmation c, String provider, String ref, String reason) {
        if (c.success()) confirm(c, provider);
        else orders.paymentFailed(c.orderCode(), provider, ref, reason);
        return new ReturnResult(c.orderCode(), c.success());
    }

    // ---------- IPN / callback server-to-server ----------

    @GetMapping("/vnpay/ipn")
    @Operation(summary = "IPN của VNPay (server tới server)")
    Map<String, String> vnpayIpn(@RequestParam Map<String, String> params) {
        VnPayGateway g = require(router.vnpay(), "VNPay");
        Optional<Confirmation> c = g.verify(params);
        if (c.isEmpty()) return Map.of("RspCode", "97", "Message", "Invalid signature");
        if (!c.get().success()) {
            orders.paymentFailed(c.get().orderCode(), "vnpay", params.get("vnp_TxnRef"), "mã " + params.get("vnp_ResponseCode"));
            return Map.of("RspCode", "00", "Message", "Confirm Success");
        }
        try {
            return orders.markPaid(c.get().orderCode(), c.get().amount(), "vnpay", c.get().providerRef())
                    ? Map.of("RspCode", "00", "Message", "Confirm Success")
                    : Map.of("RspCode", "02", "Message", "Order already confirmed");
        } catch (ApiException e) {
            log.error("IPN VNPay đơn {} không xác nhận được: {}", c.get().orderCode(), e.getMessage());
            return switch (e.status()) {
                case NOT_FOUND -> Map.of("RspCode", "01", "Message", "Order not found");
                case UNPROCESSABLE_CONTENT -> Map.of("RspCode", "04", "Message", "Invalid amount");
                default -> Map.of("RspCode", "99", "Message", "Unknown error");
            };
        }
    }

    @PostMapping("/momo/ipn")
    @Operation(summary = "IPN của MoMo (trả 204 trong 15 giây)")
    ResponseEntity<Void> momoIpn(@RequestBody Map<String, Object> body) {
        MomoGateway g = router.momo();
        if (g == null) return ResponseEntity.notFound().build();
        Confirmation c = g.verify(body).orElseThrow(() -> ApiException.badRequest("Chữ ký MoMo không hợp lệ"));
        if (c.success()) confirm(c, "momo");
        else orders.paymentFailed(c.orderCode(), "momo", String.valueOf(body.get("orderId")), String.valueOf(body.get("message")));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/zalopay/callback")
    @Operation(summary = "Callback của ZaloPay (chỉ gửi khi thanh toán thành công)")
    Map<String, Object> zalopayCallback(@RequestBody Map<String, Object> body) {
        ZaloPayGateway g = router.zalopay();
        if (g == null) return Map.of("return_code", -1, "return_message", "ZaloPay chưa bật");
        Optional<Confirmation> c = g.verifyCallback(body);
        if (c.isEmpty()) return Map.of("return_code", -1, "return_message", "mac not equal");
        try {
            orders.markPaid(c.get().orderCode(), c.get().amount(), "zalopay", c.get().providerRef());
            return Map.of("return_code", 1, "return_message", "success");
        } catch (ApiException e) {
            // return_code 2: ZaloPay không gửi lại; lỗi nghiệp vụ (đơn hủy, sai tiền) cần xử lý tay
            log.error("Callback ZaloPay đơn {} không xác nhận được: {}", c.get().orderCode(), e.getMessage());
            return Map.of("return_code", 2, "return_message", e.getMessage());
        }
    }

    @PostMapping("/payos/webhook")
    @Operation(summary = "Webhook của PayOS")
    Map<String, Object> payosWebhook(@RequestBody Map<String, Object> body) {
        PayOsGateway g = router.payos();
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

    // ---------- tiện ích ----------

    private Optional<Confirmation> safeQuery(PaymentGateway g, String ref, long orderId) {
        try {
            return g.query(ref, orderId);
        } catch (GatewayException e) {
            log.info("Tra cứu {} {} lỗi: {}", g.name(), ref, e.getMessage());
            return Optional.empty();
        }
    }

    private static <T> T require(T gateway, String name) {
        if (gateway == null) throw ApiException.notFound("Cổng " + name + " chưa bật");
        return gateway;
    }

    /** Đã kiểm chữ ký: ghi nhận tiền. Lỗi nghiệp vụ (đơn đã hủy, lệch tiền) chỉ log để shop xử lý tay, không ném ra cổng. */
    private void confirm(Confirmation c, String provider) {
        try {
            if (orders.markPaid(c.orderCode(), c.amount(), provider, c.providerRef())) {
                log.info("Đơn {} đã thanh toán qua {} ({})", c.orderCode(), provider, c.providerRef());
            }
        } catch (ApiException e) {
            log.error("Đơn {} báo đã trả qua {} ({}) nhưng không xác nhận được: {}", c.orderCode(), provider, c.providerRef(), e.getMessage());
            throw e;
        }
    }

    private static String clientIp(HttpServletRequest req) {
        String fwd = req.getHeader("X-Forwarded-For");
        return fwd != null && !fwd.isBlank() ? fwd.split(",")[0].trim() : req.getRemoteAddr();
    }

    private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20"); }
}
