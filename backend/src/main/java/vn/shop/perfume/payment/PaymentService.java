package vn.shop.perfume.payment;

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
import org.springframework.stereotype.Service;
import vn.shop.perfume.order.OrderService;
import vn.shop.perfume.order.OrderService.PaymentTarget;
import vn.shop.perfume.order.OrderStatus;
import vn.shop.perfume.order.PaymentMethod;
import vn.shop.perfume.order.PaymentStatus;
import vn.shop.perfume.payment.PaymentDtos.BankTransfer;
import vn.shop.perfume.payment.PaymentDtos.CheckoutBody;
import vn.shop.perfume.payment.PaymentDtos.CheckoutResponse;
import vn.shop.perfume.payment.PaymentDtos.MethodInfo;
import vn.shop.perfume.payment.PaymentDtos.PaymentState;
import vn.shop.perfume.payment.PaymentDtos.ReturnResult;
import vn.shop.perfume.payment.PaymentGateway.Checkout;
import vn.shop.perfume.payment.PaymentGateway.CheckoutRequest;
import vn.shop.perfume.payment.PaymentGateway.Confirmation;
import vn.shop.perfume.shared.ApiException;

/**
 * Nghiệp vụ thanh toán online: MoMo, ZaloPay, thẻ (VNPay / ZaloPay), chuyển khoản (PayOS hoặc VietQR + admin xác nhận).
 * Luồng: đặt đơn (PENDING_PAYMENT) -> checkout lấy link -> khách trả ở cổng -> cổng redirect về trang kết quả
 * (trang gọi .../{cổng}/return để kiểm chữ ký) và gọi IPN server-to-server -> đơn PAID + CONFIRMED.
 * Mọi dữ liệu từ cổng chỉ được tin sau khi kiểm chữ ký; xác nhận đơn idempotent (cổng gửi lại nhiều lần).
 */
@Service
class PaymentService {
    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    /** Trang kết quả hỏi trạng thái vài giây một lần; chỉ gọi tra cứu ở cổng tối đa mỗi 5 giây / đơn. */
    private static final long QUERY_EVERY_MS = 5_000;
    private static final int MAX_TRACKED_QUERIES = 10_000;

    private final PaymentProperties props;
    private final PaymentRouter router;
    private final OrderService orders;
    private final Map<String, Long> lastQuery = new ConcurrentHashMap<>();

    PaymentService(PaymentProperties props, PaymentRouter router, OrderService orders) {
        this.props = props;
        this.router = router;
        this.orders = orders;
    }

    // ---------- Trang thanh toán / trang kết quả ----------

    List<MethodInfo> availableMethods() {
        List<MethodInfo> out = new ArrayList<>();
        out.add(new MethodInfo(PaymentMethod.COD, "Thanh toán khi nhận hàng (COD)",
                "Kiểm tra hàng rồi trả tiền mặt cho shipper", null));
        router.gatewayFor(PaymentMethod.MOMO).ifPresent(g -> out.add(new MethodInfo(PaymentMethod.MOMO, "Ví MoMo",
                "Quét mã hoặc mở app MoMo để thanh toán", g.name())));
        router.gatewayFor(PaymentMethod.ZALOPAY).ifPresent(g -> out.add(new MethodInfo(PaymentMethod.ZALOPAY, "ZaloPay",
                "Ví ZaloPay, thẻ ATM hoặc tài khoản ngân hàng liên kết", g.name())));
        if (router.enabled(PaymentMethod.BANK_TRANSFER)) {
            boolean auto = router.gatewayFor(PaymentMethod.BANK_TRANSFER).isPresent();
            out.add(new MethodInfo(PaymentMethod.BANK_TRANSFER, "Chuyển khoản ngân hàng (VietQR)",
                    auto ? "Quét mã VietQR bằng app ngân hàng, đơn tự xác nhận khi tiền về"
                         : "Quét mã VietQR bằng app ngân hàng, shop xác nhận khi nhận được tiền",
                    auto ? "payos" : PaymentRouter.MANUAL_BANK));
        }
        router.gatewayFor(PaymentMethod.CARD).ifPresent(g -> out.add(new MethodInfo(PaymentMethod.CARD,
                "Thẻ tín dụng / ghi nợ",
                "Visa, Mastercard, JCB (qua " + ("vnpay".equals(g.name()) ? "VNPay" : "ZaloPay") + ")", g.name())));
        return out;
    }

    CheckoutResponse checkout(String code, CheckoutBody body, String clientIp) {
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
                    "Don " + target.code(), props.returnUrl(), clientIp,
                    target.method() == PaymentMethod.CARD ? "card" : null));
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

    /** Đơn chưa trả thì hỏi lại cổng (phòng khi IPN không tới, VD chạy localhost). */
    PaymentState status(String code, String phone) {
        PaymentTarget t = orders.paymentState(code, phone);
        if (t.paymentStatus() == PaymentStatus.UNPAID && t.status() == OrderStatus.PENDING_PAYMENT && t.ref() != null) {
            t = syncWithGateway(t);
        }
        boolean showBank = t.paymentStatus() == PaymentStatus.UNPAID && PaymentRouter.MANUAL_BANK.equals(t.provider())
                && props.bank() != null && props.bank().configured();
        return new PaymentState(t.code(), t.method(), t.status(), t.paymentStatus(), t.amount(), t.provider(),
                showBank ? bankInfo(t) : null);
    }

    // ---------- Cổng chuyển trình duyệt về: kiểm chữ ký rồi ghi nhận ----------

    ReturnResult vnpayReturn(Map<String, String> params) {
        VnPayGateway g = require(router.vnpay(), "VNPay");
        Confirmation c = g.verify(params).orElseThrow(() -> ApiException.badRequest("Chữ ký VNPay không hợp lệ"));
        return handleReturn(c, "vnpay", params.get("vnp_TxnRef"), "mã " + params.get("vnp_ResponseCode"));
    }

    ReturnResult momoReturn(Map<String, String> params) {
        MomoGateway g = require(router.momo(), "MoMo");
        Confirmation c = g.verify(params).orElseThrow(() -> ApiException.badRequest("Chữ ký MoMo không hợp lệ"));
        return handleReturn(c, "momo", params.get("orderId"), params.get("message"));
    }

    ReturnResult zalopayReturn(Map<String, String> params) {
        ZaloPayGateway g = require(router.zalopay(), "ZaloPay");
        Confirmation c = g.verifyRedirect(params).orElseThrow(() -> ApiException.badRequest("Checksum ZaloPay không hợp lệ"));
        if (c.success()) {
            // Redirect của ZaloPay không có mã giao dịch: hỏi lại cổng để lấy zp_trans_id và số tiền chắc chắn
            Optional<Confirmation> q = safeQuery(g, params.get("apptransid"), 0);
            if (q.isPresent() && q.get().success()) c = q.get();
        }
        return handleReturn(c, "zalopay", params.get("apptransid"), "status " + params.get("status"));
    }

    /** Tham số redirect của PayOS KHÔNG có chữ ký nên chỉ dùng để hỏi lại PayOS. */
    ReturnResult payosReturn(long payosOrderCode) {
        PayOsGateway g = require(router.payos(), "PayOS");
        long orderId = payosOrderCode / PayOsGateway.ATTEMPT_RANGE;
        String code = orders.codeOf(orderId).orElseThrow(() -> ApiException.notFound("Đơn"));
        Optional<Confirmation> c = safeQuery(g, String.valueOf(payosOrderCode), orderId);
        if (c.isEmpty()) return new ReturnResult(code, false);
        return handleReturn(new Confirmation(code, orderId, c.get().amount(), c.get().success(), c.get().providerRef()),
                "payos", String.valueOf(payosOrderCode), "PayOS báo hủy / hết hạn");
    }

    // ---------- IPN / callback server-to-server (định dạng trả về do từng cổng quy định) ----------

    Map<String, String> vnpayIpn(Map<String, String> params) {
        VnPayGateway g = require(router.vnpay(), "VNPay");
        Optional<Confirmation> c = g.verify(params);
        if (c.isEmpty()) return vnpayAck("97", "Invalid signature");
        if (!c.get().success()) {
            orders.paymentFailed(c.get().orderCode(), "vnpay", params.get("vnp_TxnRef"), "mã " + params.get("vnp_ResponseCode"));
            return vnpayAck("00", "Confirm Success");
        }
        try {
            return orders.markPaid(c.get().orderCode(), c.get().amount(), "vnpay", c.get().providerRef())
                    ? vnpayAck("00", "Confirm Success")
                    : vnpayAck("02", "Order already confirmed");
        } catch (ApiException e) {
            log.error("IPN VNPay đơn {} không xác nhận được: {}", c.get().orderCode(), e.getMessage());
            return switch (e.status()) {
                case NOT_FOUND -> vnpayAck("01", "Order not found");
                case UNPROCESSABLE_CONTENT -> vnpayAck("04", "Invalid amount");
                default -> vnpayAck("99", "Unknown error");
            };
        }
    }

    /** @return false nếu MoMo chưa bật. */
    boolean momoIpn(Map<String, Object> body) {
        MomoGateway g = router.momo();
        if (g == null) return false;
        Confirmation c = g.verify(body).orElseThrow(() -> ApiException.badRequest("Chữ ký MoMo không hợp lệ"));
        if (c.success()) confirm(c, "momo");
        else orders.paymentFailed(c.orderCode(), "momo", String.valueOf(body.get("orderId")), String.valueOf(body.get("message")));
        return true;
    }

    Map<String, Object> zalopayCallback(Map<String, Object> body) {
        ZaloPayGateway g = router.zalopay();
        if (g == null) return zalopayAck(-1, "ZaloPay chưa bật");
        Optional<Confirmation> c = g.verifyCallback(body);
        if (c.isEmpty()) return zalopayAck(-1, "mac not equal");
        try {
            orders.markPaid(c.get().orderCode(), c.get().amount(), "zalopay", c.get().providerRef());
            return zalopayAck(1, "success");
        } catch (ApiException e) {
            // return_code 2: ZaloPay không gửi lại; lỗi nghiệp vụ (đơn hủy, sai tiền) cần xử lý tay
            log.error("Callback ZaloPay đơn {} không xác nhận được: {}", c.get().orderCode(), e.getMessage());
            return zalopayAck(2, e.getMessage());
        }
    }

    void payosWebhook(Map<String, Object> body) {
        PayOsGateway g = router.payos();
        if (g == null) throw ApiException.notFound("Cổng PayOS chưa bật");
        Confirmation c = g.verify(body).orElseThrow(() -> ApiException.badRequest("Chữ ký PayOS không hợp lệ"));
        if (!c.success()) return;
        // PayOS gửi webhook thử khi đăng ký URL (orderCode không thuộc đơn nào): vẫn trả success để đăng ký được
        orders.codeOf(c.orderId()).ifPresentOrElse(
                code -> confirm(new Confirmation(code, c.orderId(), c.amount(), true, c.providerRef()), "payos"),
                () -> log.info("PayOS webhook cho orderCode không có đơn tương ứng (có thể là webhook thử)"));
    }

    // ---------- nội bộ ----------

    private PaymentTarget syncWithGateway(PaymentTarget t) {
        Optional<PaymentGateway> g = router.byName(t.provider());
        if (g.isEmpty() || !dueForQuery(t.code())) return t;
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

    /** Giới hạn tần suất hỏi cổng cho mỗi đơn. */
    private boolean dueForQuery(String orderCode) {
        long now = System.currentTimeMillis();
        Long last = lastQuery.get(orderCode);
        if (last != null && now - last < QUERY_EVERY_MS) return false;
        lastQuery.put(orderCode, now);
        if (lastQuery.size() > MAX_TRACKED_QUERIES) lastQuery.clear();
        return true;
    }

    private ReturnResult handleReturn(Confirmation c, String provider, String ref, String reason) {
        if (c.success()) confirm(c, provider);
        else orders.paymentFailed(c.orderCode(), provider, ref, reason);
        return new ReturnResult(c.orderCode(), c.success());
    }

    /** Đã kiểm chữ ký: ghi nhận tiền. Lỗi nghiệp vụ (đơn đã hủy, lệch tiền) được log để shop xử lý tay rồi ném lại. */
    private void confirm(Confirmation c, String provider) {
        try {
            if (orders.markPaid(c.orderCode(), c.amount(), provider, c.providerRef())) {
                log.info("Đơn {} đã thanh toán qua {} ({})", c.orderCode(), provider, c.providerRef());
            }
        } catch (ApiException e) {
            log.error("Đơn {} báo đã trả qua {} ({}) nhưng không xác nhận được: {}",
                    c.orderCode(), provider, c.providerRef(), e.getMessage());
            throw e;
        }
    }

    private Optional<Confirmation> safeQuery(PaymentGateway g, String ref, long orderId) {
        try {
            return g.query(ref, orderId);
        } catch (GatewayException e) {
            log.info("Tra cứu {} {} lỗi: {}", g.name(), ref, e.getMessage());
            return Optional.empty();
        }
    }

    private BankTransfer bankInfo(PaymentTarget t) {
        PaymentProperties.Bank b = props.bank();
        // Nội dung chuyển khoản = mã đơn (không dấu, không cách) để shop đối chiếu sao kê
        String qr = "https://img.vietqr.io/image/" + b.bin() + "-" + b.accountNo() + "-compact2.png?amount=" + t.amount()
                + "&addInfo=" + enc(t.code()) + "&accountName=" + enc(b.accountName());
        return new BankTransfer(b.bankName(), b.bin(), b.accountNo(), b.accountName(), t.amount(), t.code(), qr);
    }

    private static <T> T require(T gateway, String name) {
        if (gateway == null) throw ApiException.notFound("Cổng " + name + " chưa bật");
        return gateway;
    }

    private static Map<String, String> vnpayAck(String code, String message) {
        return Map.of("RspCode", code, "Message", message);
    }

    private static Map<String, Object> zalopayAck(int code, String message) {
        return Map.of("return_code", code, "return_message", message);
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
