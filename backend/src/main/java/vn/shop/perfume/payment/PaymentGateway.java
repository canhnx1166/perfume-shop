package vn.shop.perfume.payment;

/** Một cổng thanh toán online. Mỗi adapter (VNPay/MoMo/PayOS) tự ký request và kiểm chữ ký callback. */
interface PaymentGateway {
    String name();

    Checkout createCheckout(CheckoutRequest request);

    record CheckoutRequest(long orderId, String orderCode, long amount, String description, String returnUrl, String clientIp) {}

    record Checkout(String provider, String checkoutUrl) {}

    /** Kết quả callback ĐÃ kiểm chữ ký. */
    record Confirmation(String orderCode, Long orderId, long amount, boolean success, String providerRef) {}
}
