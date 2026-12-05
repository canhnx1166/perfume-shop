package vn.shop.perfume.order;

import java.util.List;

/**
 * Sự kiện của module order (API công khai cho module khác lắng nghe bằng @ApplicationModuleListener).
 * Được lưu vào bảng event_publication cùng transaction (Spring Modulith Event Publication Registry),
 * nên nếu listener lỗi (vd. n8n không phản hồi) sự kiện vẫn còn và được gửi lại.
 */
public final class OrderEvents {
    private OrderEvents() {}

    public record Line(String sku, String name, int qty, long unitPrice) {}

    /** Khách vừa đặt đơn thành công. */
    public record OrderPlaced(String code, String customerName, String customerPhone, long total, String couponCode, List<Line> items) {}

    /** Đơn bị hủy (khách, nhân viên hoặc job quá hạn thanh toán). */
    public record OrderCancelled(String code, String reason, String by) {}

    /** Đơn đổi trạng thái (xác nhận, giao, đã giao...). */
    /** Cổng thanh toán online xác nhận đã nhận tiền. */
    public record OrderPaid(String code, long amount, String provider, String providerRef) {}

    public record OrderStatusChanged(String code, OrderStatus from, OrderStatus to) {}
}
