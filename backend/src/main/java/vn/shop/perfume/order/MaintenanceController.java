package vn.shop.perfume.order;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Tác vụ bảo trì admin chạy tay (bình thường chạy theo lịch trong {@link CartCleanupJob}). */
@RestController
@RequestMapping("/api/v1/admin/maintenance")
@PreAuthorize("hasRole('ADMIN')")
@SecurityRequirement(name = "bearer")
class MaintenanceController {
    private static final int BATCH_SIZE = 500;

    private final CartCleanupJob cartCleanup;

    MaintenanceController(CartCleanupJob cartCleanup) {
        this.cartCleanup = cartCleanup;
    }

    record CleanupResult(int deletedCarts) {}

    @PostMapping("/cleanup-carts")
    @Operation(summary = "Xóa giỏ hàng khách vãng lai không đụng tới quá số ngày chỉ định")
    CleanupResult cleanupCarts(@RequestParam(defaultValue = "30") int days) {
        return new CleanupResult(cartCleanup.cleanup(days, BATCH_SIZE));
    }
}
