package vn.shop.perfume.order;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import vn.shop.perfume.order.OrderDtos.*;
import vn.shop.perfume.shared.CurrentUser;
import vn.shop.perfume.shared.PageResponse;

@RestController
@RequestMapping("/api/v1/admin/orders")
@PreAuthorize("hasAnyRole('ADMIN','STAFF')")
@SecurityRequirement(name = "bearer")
@Tag(name = "Orders (admin)")
class OrderAdminController {
    private final OrderService orders;

    OrderAdminController(OrderService orders) { this.orders = orders; }

    @GetMapping
    PageResponse<OrderView> list(@RequestParam(required = false) OrderStatus status,
                                 @RequestParam(required = false) String q,
                                 @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return orders.adminList(status, q, page, size);
    }

    @GetMapping("/counts")
    java.util.Map<OrderStatus, Long> counts() { return orders.countByStatus(null); }

    @GetMapping("/{code}")
    OrderView get(@PathVariable String code) { return orders.adminGet(code); }

    @PostMapping("/{code}/mark-paid")
    @io.swagger.v3.oas.annotations.Operation(summary = "Xác nhận đã nhận tiền (chuyển khoản đối soát tay): đơn chờ thanh toán -> chờ lấy hàng")
    OrderView markPaid(@PathVariable String code) {
        return orders.adminMarkPaid(code, CurrentUser.subject().orElse("unknown"));
    }

    @PatchMapping("/{code}/status")
    OrderView status(@PathVariable String code, @Valid @RequestBody StatusChangeRequest r) {
        return orders.changeStatus(code, r.status(), r.note(), CurrentUser.subject().orElse("unknown"));
    }
}
