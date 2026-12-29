package vn.shop.perfume.order;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;

interface OrderRepository extends JpaRepository<Order, Long> {
    Optional<Order> findByCode(String code);

    Optional<Order> findByIdempotencyKey(String key);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.code = :code")
    Optional<Order> lockByCode(String code);

    Page<Order> findByStatus(OrderStatus status, Pageable pageable);

    Page<Order> findByUserId(Long userId, Pageable pageable);

    Page<Order> findByUserIdAndStatus(Long userId, OrderStatus status, Pageable pageable);

    @Query("""
            select o from Order o where (:status is null or o.status = :status)
            and (:q = '' or o.code like concat('%', upper(:q), '%') or o.customerPhone like concat('%', :q, '%')
                 or lower(o.customerName) like lower(concat('%', :q, '%')))
            """)
    Page<Order> adminSearch(OrderStatus status, String q, Pageable pageable);

    @Query("""
            select o.code from Order o where o.status = vn.shop.perfume.order.OrderStatus.PENDING_PAYMENT
            and o.paymentStatus = vn.shop.perfume.order.PaymentStatus.UNPAID
            and ((o.paymentMethod <> vn.shop.perfume.order.PaymentMethod.BANK_TRANSFER and o.createdAt < :before)
                 or (o.paymentMethod = vn.shop.perfume.order.PaymentMethod.BANK_TRANSFER and o.createdAt < :bankBefore))
            """)
    List<String> findExpiredPendingPayment(Instant before, Instant bankBefore);
}
