package vn.shop.perfume.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class OrderDtos {
    private OrderDtos() {}

    public record ItemRequest(@NotBlank @Size(max = 60) String sku, @Min(1) @Max(10) int qty) {}

    public record AddressRequest(@NotBlank @Size(max = 255) String line1,
                                 @Size(max = 120) String ward,
                                 @Size(max = 120) String district,
                                 @NotBlank @Size(max = 120) String province) {}

    /** selectedSkus: chỉ đặt các món này trong giỏ cartId (món còn lại giữ trong giỏ); null = cả giỏ. */
    public record PlaceOrderRequest(UUID cartId,
                                    @Size(max = 20) List<@NotBlank String> selectedSkus,
                                    @Size(max = 20) List<@Valid ItemRequest> items,
                                    @NotBlank @Size(max = 120) String customerName,
                                    @NotBlank @Pattern(regexp = "^(0|\\+84)[0-9]{9}$", message = "Số điện thoại không hợp lệ") String customerPhone,
                                    @Email @Size(max = 160) String customerEmail,
                                    @NotNull @Valid AddressRequest shippingAddress,
                                    @Size(max = 500) String note,
                                    @NotNull PaymentMethod paymentMethod,
                                    @Size(max = 40) String couponCode) {}

    public record QuoteRequest(UUID cartId, @Size(max = 20) List<@NotBlank String> selectedSkus, @Size(max = 20) List<@Valid ItemRequest> items,
                               @Size(max = 40) String couponCode, String customerPhone) {}

    /** Một SKU có thể có 2 dòng: phần được giá deal (dealName khác null) và phần giá thường. */
    public record QuoteLine(String sku, String name, String imageUrl, String productSlug, String brandSlug,
                            long unitPrice, long listPrice, boolean flashSale, String dealName, int qty, int available, long lineTotal) {}

    public record Quote(List<QuoteLine> items, long subtotal, long discount, String couponCode, String couponError,
                        long shippingFee, long total, long freeShippingThreshold) {}

    public record OrderItemView(String sku, String productName, long unitPrice, Long listPrice, int qty, long lineTotal) {}

    public record StatusEvent(OrderStatus status, String note, Instant at) {}

    public record OrderView(String code, OrderStatus status, PaymentMethod paymentMethod, PaymentStatus paymentStatus, String paymentProvider,
                            String customerName, String customerPhone, String customerEmail,
                            AddressRequest shippingAddress, String note,
                            List<OrderItemView> items, long subtotal, long discount, String couponCode,
                            long shippingFee, long total, String cancelReason, Instant createdAt, Instant paidAt,
                            List<StatusEvent> history) {}

    public record CancelRequest(@Size(max = 300) String reason) {}

    public record StatusChangeRequest(@NotNull OrderStatus status, @Size(max = 300) String note) {}

    // ----- Cart -----
    public record CartItemRequest(@NotBlank String sku, @Min(1) @Max(10) int qty) {}
    public record CartQtyRequest(@Min(1) @Max(10) int qty) {}
    public record CartLine(String sku, String name, String productSlug, String brandSlug, String imageUrl,
                           long unitPrice, long listPrice, boolean flashSale, int qty, int available, boolean sellable,
                           long lineTotal) {}
    public record CartView(UUID cartId, List<CartLine> items, long subtotal, int totalQty) {}
}
