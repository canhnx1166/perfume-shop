package vn.shop.perfume.order;

/**
 * Module payment cài đặt interface này để module order biết phương thức nào đang bật (đủ khóa cổng),
 * mà order không phụ thuộc ngược vào payment.
 */
public interface PaymentMethodPolicy {
    boolean enabled(PaymentMethod method);
}
