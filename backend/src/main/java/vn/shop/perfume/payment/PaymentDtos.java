package vn.shop.perfume.payment;

import vn.shop.perfume.order.OrderStatus;
import vn.shop.perfume.order.PaymentMethod;
import vn.shop.perfume.order.PaymentStatus;

/** Dữ liệu vào/ra của API thanh toán (cho trang thanh toán và trang kết quả). */
final class PaymentDtos {
    private PaymentDtos() {}

    record MethodInfo(PaymentMethod method, String label, String description, String provider) {}

    /** phone: SĐT đặt hàng (khách vãng lai); chủ đơn đã đăng nhập có thể bỏ trống. */
    record CheckoutBody(String phone, PaymentMethod method) {}

    /** Chuyển khoản đối soát tay: thông tin để khách chuyển đúng số tiền + nội dung. */
    record BankTransfer(String bankName, String bin, String accountNo, String accountName, long amount,
                        String content, String qrUrl) {}

    record CheckoutResponse(String orderCode, PaymentMethod method, String provider, String checkoutUrl,
                            BankTransfer bank) {}

    record PaymentState(String orderCode, PaymentMethod method, OrderStatus status, PaymentStatus paymentStatus,
                        long total, String provider, BankTransfer bank) {}

    record ReturnResult(String orderCode, boolean success) {}
}
