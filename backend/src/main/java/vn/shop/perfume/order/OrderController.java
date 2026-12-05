package vn.shop.perfume.order;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.shop.perfume.order.OrderDtos.*;
import vn.shop.perfume.shared.PageResponse;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Cart & Orders")
class OrderController {
    private final OrderService orders;
    private final CartService carts;

    OrderController(OrderService orders, CartService carts) { this.orders = orders; this.carts = carts; }

    // ----- cart -----
    @PostMapping("/cart") @ResponseStatus(HttpStatus.CREATED)
    CartView createCart() { return carts.create(); }

    @GetMapping("/cart/{cartId}")
    CartView cart(@PathVariable UUID cartId) { return carts.get(cartId); }

    @PostMapping("/cart/{cartId}/items")
    CartView add(@PathVariable UUID cartId, @Valid @RequestBody CartItemRequest r) { return carts.addItem(cartId, r.sku(), r.qty()); }

    @PatchMapping("/cart/{cartId}/items/{sku}")
    CartView setQty(@PathVariable UUID cartId, @PathVariable String sku, @Valid @RequestBody CartQtyRequest r) {
        return carts.setQty(cartId, sku, r.qty());
    }

    @DeleteMapping("/cart/{cartId}/items/{sku}")
    CartView remove(@PathVariable UUID cartId, @PathVariable String sku) { return carts.removeItem(cartId, sku); }

    // ----- orders -----
    @PostMapping("/orders")
    @Operation(summary = "Đặt đơn. Header Idempotency-Key bắt buộc (UUID do client sinh mỗi lần bấm Đặt hàng).")
    ResponseEntity<OrderView> place(@RequestHeader(value = "Idempotency-Key", required = false) String key,
                                    @Valid @RequestBody PlaceOrderRequest r) {
        OrderService.PlaceResult res = orders.place(key, r);
        return ResponseEntity.status(res.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .header("Idempotent-Replayed", String.valueOf(res.replayed()))
                .body(res.order());
    }

    @GetMapping("/orders/{code}")
    @Operation(summary = "Tra cứu đơn: khách vãng lai cần ?phone= khớp SĐT đặt hàng")
    OrderView lookup(@PathVariable String code, @RequestParam(required = false) String phone) {
        return orders.lookup(code, phone);
    }

    @PostMapping("/orders/quote")
    @Operation(summary = "Báo giá giỏ/đơn: giá flash sale, mã giảm giá, phí ship. Không giữ kho.")
    Quote quote(@Valid @RequestBody QuoteRequest r) { return orders.quote(r); }

    @GetMapping("/me/orders")
    @SecurityRequirement(name = "bearer")
    PageResponse<OrderView> mine(@RequestParam(required = false) OrderStatus status,
                                 @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "10") int size) {
        return orders.myOrders(status, page, size);
    }

    @GetMapping("/me/orders/counts")
    @SecurityRequirement(name = "bearer")
    java.util.Map<OrderStatus, Long> myCounts() {
        return orders.countByStatus(vn.shop.perfume.shared.CurrentUser.id()
                .orElseThrow(() -> vn.shop.perfume.shared.ApiException.unauthorized("Cần đăng nhập")));
    }

    @PostMapping("/me/orders/{code}/cancel")
    @SecurityRequirement(name = "bearer")
    OrderView cancel(@PathVariable String code, @Valid @RequestBody(required = false) CancelRequest r) {
        return orders.cancelByCustomer(code, r == null ? null : r.reason());
    }
}
