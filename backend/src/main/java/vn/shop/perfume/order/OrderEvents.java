package vn.shop.perfume.order;

import java.time.Instant;
import java.util.List;

/**
 * Sự kiện của module order (API công khai cho module khác lắng nghe bằng @ApplicationModuleListener).
 * Được lưu vào bảng event_publication cùng transaction (Spring Modulith Event Publication Registry),
 * nên nếu listener lỗi (vd. n8n không phản hồi) sự kiện vẫn còn và được gửi lại.
 */
public final class OrderEvents {
    private OrderEvents() {}

    public record Line(String sku, String name, int qty, long unitPrice) {}

    /** Khách vừa đặt đơn thành công. placedAt: giờ đặt thật, khác giờ gửi tin khi phải gửi lại (null ở sự kiện cũ). */
    public record OrderPlaced(String code, String customerName, String customerPhone, long total, String couponCode,
                              PaymentMethod paymentMethod, List<Line> items, Instant placedAt) {}

    /** Đơn bị hủy (khách, nhân viên hoặc job quá hạn thanh toán). */
    public record OrderCancelled(String code, String reason, String by) {}

    /** Cổng thanh toán online (hoặc admin, với chuyển khoản đối soát tay) xác nhận đã nhận tiền. */
    public record OrderPaid(String code, long amount, String provider, String providerRef) {}

    /** Khách quay về từ cổng nhưng thanh toán không thành (hủy, hết hạn, lỗi): để n8n nhắc khách / shop gọi lại. */
    public record OrderPaymentFailed(String code, String provider, String reason) {}

    /** Đơn đổi trạng thái (xác nhận, giao, đã giao...). */
    public record OrderStatusChanged(String code, OrderStatus from, OrderStatus to) {}
}
