package vn.shop.perfume.shared;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Nhận ra đơn đặt để thử: lời nhắn của đơn chứa thẻ SIMULATION_ORDER_TAG (mặc định #giaothu).
 * Dịch vụ giao hàng giả lập chỉ được đụng vào các đơn này, vì "đã giao" sẽ trừ kho và ghi doanh thu COD.
 * Để trống thẻ = không đơn nào là đơn thử.
 */
@Component
public class SimulatedOrders {
    private final String tag;

    SimulatedOrders(@Value("${app.simulation.order-tag:}") String tag) { this.tag = tag.trim(); }

    public boolean matches(String orderNote) {
        return !tag.isEmpty() && orderNote != null && orderNote.contains(tag);
    }
}
