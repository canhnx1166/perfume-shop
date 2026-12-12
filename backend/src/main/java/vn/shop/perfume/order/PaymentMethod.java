package vn.shop.perfume.order;

/**
 * COD: trả khi nhận hàng. Các phương thức còn lại trả trước, đơn ở PENDING_PAYMENT tới khi cổng (hoặc admin,
 * với chuyển khoản tự đối soát tay) xác nhận đã nhận tiền. CARD: thẻ quốc tế/nội địa qua VNPay (hoặc ZaloPay).
 */
public enum PaymentMethod {
    COD, MOMO, ZALOPAY, BANK_TRANSFER, CARD;

    public boolean prepaid() { return this != COD; }
}
