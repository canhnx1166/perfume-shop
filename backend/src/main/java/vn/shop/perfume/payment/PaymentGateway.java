package vn.shop.perfume.payment;

import java.util.Optional;

/** Một cổng thanh toán online. Mỗi adapter (VNPay/MoMo/ZaloPay/PayOS) tự ký request và kiểm chữ ký callback. */
interface PaymentGateway {
    String name();

    Checkout createCheckout(CheckoutRequest request);

    /**
     * Hỏi cổng trạng thái giao dịch (dùng khi IPN không tới, VD chạy localhost). empty = chưa có kết quả
     * (khách chưa trả xong / cổng không hỗ trợ tra cứu); success=false = giao dịch đã thất bại/hủy/hết hạn.
     */
    default Optional<Confirmation> query(String ref, long orderId) { return Optional.empty(); }

    /** channel: "card" khi khách chọn thanh toán thẻ (cổng mở thẳng form thẻ), null = để cổng tự cho chọn. */
    record CheckoutRequest(long orderId, String orderCode, long amount, String description, String returnUrl,
                           String clientIp, String channel) {
        CheckoutRequest(long orderId, String orderCode, long amount, String description, String returnUrl, String clientIp) {
            this(orderId, orderCode, amount, description, returnUrl, clientIp, null);
        }
        boolean card() { return "card".equals(channel); }
    }

    /** ref: mã giao dịch phía shop gửi cổng (mỗi lần tạo một mã mới), lưu lại để tra cứu. */
    record Checkout(String provider, String checkoutUrl, String ref) {
        Checkout(String provider, String checkoutUrl) { this(provider, checkoutUrl, null); }
    }

    /** Kết quả callback/tra cứu ĐÃ kiểm chữ ký (hoặc lấy trực tiếp từ API của cổng qua HTTPS). */
    record Confirmation(String orderCode, Long orderId, long amount, boolean success, String providerRef) {}

    /** Mã giao dịch dạng "<mã đơn><sep><hậu tố>" -> mã đơn. Mã đơn chỉ gồm chữ hoa + số nên không lẫn dấu ngăn. */
    static String orderCodeOf(String ref, char sep) {
        if (ref == null) return null;
        int i = ref.indexOf(sep);
        return i < 0 ? ref : ref.substring(0, i);
    }
}
