package vn.shop.perfume.order;

import java.util.Map;
import java.util.Set;

/**
 * NEW: đơn COD vừa đặt, chờ shop gọi xác nhận. PENDING_PAYMENT: đơn thanh toán online (Sprint 3).
 * Tồn kho: giữ chỗ khi đặt -> xuất kho thật khi SHIPPING -> trả chỗ nếu CANCELLED trước khi giao.
 */
public enum OrderStatus {
    NEW, PENDING_PAYMENT, CONFIRMED, SHIPPING, DELIVERED, CANCELLED;

    private static final Map<OrderStatus, Set<OrderStatus>> ALLOWED = Map.of(
            NEW, Set.of(CONFIRMED, CANCELLED),
            PENDING_PAYMENT, Set.of(CONFIRMED, CANCELLED),
            CONFIRMED, Set.of(SHIPPING, CANCELLED),
            SHIPPING, Set.of(DELIVERED),
            DELIVERED, Set.of(),
            CANCELLED, Set.of());

    public boolean canMoveTo(OrderStatus next) { return ALLOWED.get(this).contains(next); }

    public boolean holdsReservation() { return this == NEW || this == PENDING_PAYMENT || this == CONFIRMED; }
}
