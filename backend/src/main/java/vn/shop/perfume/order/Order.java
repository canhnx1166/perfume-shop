package vn.shop.perfume.order;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "orders")
public class Order {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String code;
    private Long userId;
    @Enumerated(EnumType.STRING)
    private OrderStatus status;
    private long subtotal;
    private long discount;
    private long shippingFee;
    private long total;
    @Enumerated(EnumType.STRING)
    private PaymentMethod paymentMethod;
    @Enumerated(EnumType.STRING)
    private PaymentStatus paymentStatus = PaymentStatus.UNPAID;
    private String paymentProvider;
    private String paymentRef;
    private String idempotencyKey;
    private String requestHash;
    private String customerName;
    private String customerPhone;
    private String customerEmail;
    @JdbcTypeCode(SqlTypes.JSON)
    private String shippingAddress;
    private String note;
    private String cancelReason;
    private String couponCode;
    private Instant createdAt = Instant.now();
    private Instant paidAt;
    private Instant updatedAt = Instant.now();

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    private List<OrderItem> items = new ArrayList<>();

    protected Order() {}

    Order(String code, Long userId, OrderStatus status, PaymentMethod method, String idempotencyKey, String requestHash,
          String customerName, String customerPhone, String customerEmail, String shippingAddressJson, String note) {
        this.code = code; this.userId = userId; this.status = status; this.paymentMethod = method;
        this.idempotencyKey = idempotencyKey; this.requestHash = requestHash; this.customerName = customerName;
        this.customerPhone = customerPhone; this.customerEmail = customerEmail;
        this.shippingAddress = shippingAddressJson; this.note = note;
    }

    void addItem(Long variantId, String sku, String name, long unitPrice, long listPrice, Long flashItemId,
                 Long dealId, long costPrice, int qty) {
        items.add(new OrderItem(this, variantId, sku, name, unitPrice, listPrice, flashItemId, dealId, costPrice, qty));
    }

    void price(long discount, String couponCode, long shippingFee) {
        this.subtotal = items.stream().mapToLong(OrderItem::lineTotal).sum();
        this.discount = discount;
        this.couponCode = couponCode;
        this.shippingFee = shippingFee;
        this.total = subtotal - discount + shippingFee;
    }

    void moveTo(OrderStatus next) {
        this.status = next;
        this.updatedAt = Instant.now();
        if (next == OrderStatus.DELIVERED && paymentMethod == PaymentMethod.COD) {
            this.paymentStatus = PaymentStatus.PAID;
            this.paidAt = updatedAt;
        }
    }

    void markPaid() {
        this.paymentStatus = PaymentStatus.PAID;
        this.paidAt = Instant.now();
        this.updatedAt = paidAt;
    }

    /** Lần tạo phiên thanh toán gần nhất: cổng nào, mã giao dịch phía shop (để tra cứu khi IPN không tới). */
    void paymentAttempt(String provider, String ref) {
        this.paymentProvider = provider;
        this.paymentRef = ref;
        this.updatedAt = Instant.now();
    }

    /** Khách đổi phương thức trả trước khác khi lần thanh toán trước không thành. */
    void changePaymentMethod(PaymentMethod method) {
        this.paymentMethod = method;
        this.updatedAt = Instant.now();
    }

    void cancel(String reason) { moveTo(OrderStatus.CANCELLED); this.cancelReason = reason; }

    public Long getId() { return id; }
    public String getCode() { return code; }
    public Long getUserId() { return userId; }
    public OrderStatus getStatus() { return status; }
    public long getSubtotal() { return subtotal; }
    public long getDiscount() { return discount; }
    public long getShippingFee() { return shippingFee; }
    public long getTotal() { return total; }
    public PaymentMethod getPaymentMethod() { return paymentMethod; }
    public PaymentStatus getPaymentStatus() { return paymentStatus; }
    public String getPaymentProvider() { return paymentProvider; }
    public String getPaymentRef() { return paymentRef; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getRequestHash() { return requestHash; }
    public String getCustomerName() { return customerName; }
    public String getCustomerPhone() { return customerPhone; }
    public String getCustomerEmail() { return customerEmail; }
    public String getShippingAddress() { return shippingAddress; }
    public String getNote() { return note; }
    public String getCancelReason() { return cancelReason; }
    public String getCouponCode() { return couponCode; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getPaidAt() { return paidAt; }
    public List<OrderItem> getItems() { return items; }
}
