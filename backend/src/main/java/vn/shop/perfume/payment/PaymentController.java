package vn.shop.perfume.payment;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.shop.perfume.payment.PaymentDtos.CheckoutBody;
import vn.shop.perfume.payment.PaymentDtos.CheckoutResponse;
import vn.shop.perfume.payment.PaymentDtos.MethodInfo;
import vn.shop.perfume.payment.PaymentDtos.PaymentState;
import vn.shop.perfume.payment.PaymentDtos.ReturnResult;

/** API thanh toán online. Nghiệp vụ nằm ở {@link PaymentService}; lớp này chỉ ánh xạ HTTP. */
@RestController
@RequestMapping("/api/v1/payments")
@Tag(name = "Thanh toán online")
class PaymentController {
    private final PaymentService payments;

    PaymentController(PaymentService payments) {
        this.payments = payments;
    }

    // ---------- Cho trang thanh toán / trang kết quả ----------

    @GetMapping("/methods")
    @Operation(summary = "Các phương thức thanh toán đang bật (COD luôn có; phương thức khác chỉ khi đủ khóa cổng)")
    List<MethodInfo> methods() {
        return payments.availableMethods();
    }

    @PostMapping("/{code}/checkout")
    @Operation(summary = "Tạo phiên thanh toán cho đơn chờ thanh toán (khách vãng lai xác thực bằng SĐT đặt hàng); "
            + "method để đổi sang phương thức trả trước khác khi lần trước không thành")
    CheckoutResponse checkout(@PathVariable String code, @Valid @RequestBody CheckoutBody body, HttpServletRequest req) {
        return payments.checkout(code, body, clientIp(req));
    }

    @GetMapping("/{code}/status")
    @Operation(summary = "Trạng thái thanh toán của đơn cho trang kết quả. Đơn chưa trả thì hỏi lại cổng "
            + "(phòng khi IPN không tới, VD chạy localhost)")
    PaymentState status(@PathVariable String code, @RequestParam(required = false) String phone) {
        return payments.status(code, phone);
    }

    // ---------- Cổng chuyển trình duyệt về: trang kết quả gửi lại tham số để kiểm chữ ký ----------

    @GetMapping("/vnpay/return")
    @Operation(summary = "VNPay chuyển trình duyệt về: kiểm chữ ký, trả kết quả cho trang kết quả thanh toán")
    ReturnResult vnpayReturn(@RequestParam Map<String, String> params) {
        return payments.vnpayReturn(params);
    }

    @GetMapping("/momo/return")
    @Operation(summary = "MoMo chuyển trình duyệt về (redirectUrl): kiểm chữ ký như IPN")
    ReturnResult momoReturn(@RequestParam Map<String, String> params) {
        return payments.momoReturn(params);
    }

    @GetMapping("/zalopay/return")
    @Operation(summary = "ZaloPay chuyển trình duyệt về: kiểm checksum bằng key2")
    ReturnResult zalopayReturn(@RequestParam Map<String, String> params) {
        return payments.zalopayReturn(params);
    }

    @GetMapping("/payos/return")
    @Operation(summary = "PayOS chuyển trình duyệt về: tham số KHÔNG có chữ ký nên chỉ dùng để hỏi lại PayOS")
    ReturnResult payosReturn(@RequestParam long orderCode) {
        return payments.payosReturn(orderCode);
    }

    // ---------- IPN / callback server-to-server: định dạng phản hồi do cổng quy định ----------

    @GetMapping("/vnpay/ipn")
    @Operation(summary = "IPN của VNPay (server tới server)")
    Map<String, String> vnpayIpn(@RequestParam Map<String, String> params) {
        return payments.vnpayIpn(params);
    }

    @PostMapping("/momo/ipn")
    @Operation(summary = "IPN của MoMo (trả 204 trong 15 giây)")
    ResponseEntity<Void> momoIpn(@RequestBody Map<String, Object> body) {
        return payments.momoIpn(body) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @PostMapping("/zalopay/callback")
    @Operation(summary = "Callback của ZaloPay (chỉ gửi khi thanh toán thành công)")
    Map<String, Object> zalopayCallback(@RequestBody Map<String, Object> body) {
        return payments.zalopayCallback(body);
    }

    @PostMapping("/payos/webhook")
    @Operation(summary = "Webhook của PayOS")
    Map<String, Object> payosWebhook(@RequestBody Map<String, Object> body) {
        payments.payosWebhook(body);
        return Map.of("success", true);
    }

    private static String clientIp(HttpServletRequest req) {
        String fwd = req.getHeader("X-Forwarded-For");
        return fwd != null && !fwd.isBlank() ? fwd.split(",")[0].trim() : req.getRemoteAddr();
    }
}
