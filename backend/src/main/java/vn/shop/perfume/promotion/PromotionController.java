package vn.shop.perfume.promotion;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Promotion")
class PromotionController {
    private final PromotionQueries queries;
    private final PromotionAdminService admin;
    private final DealService deals;

    PromotionController(PromotionQueries queries, PromotionAdminService admin, DealService deals) {
        this.queries = queries; this.admin = admin; this.deals = deals;
    }

    @GetMapping("/flash-sales/current")
    ResponseEntity<PromotionQueries.FlashSaleView> current() {
        return queries.current().map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/flash-sales/upcoming")
    List<PromotionQueries.FlashSaleView> upcoming() { return queries.upcoming(); }

    @GetMapping("/coupons")
    List<PromotionQueries.PublicCoupon> coupons() { return queries.activeCoupons(); }

    @GetMapping("/deals")
    @Operation(summary = "Deal mua kèm / combo đang chạy của một sản phẩm")
    List<DealService.DealView> deals(@RequestParam String product) { return deals.forProduct(product); }

    // ----- admin -----
    @GetMapping("/admin/deals") @PreAuthorize("hasAnyRole('ADMIN','STAFF')") @SecurityRequirement(name = "bearer")
    List<DealService.DealView> listDeals() { return deals.list(); }

    @PostMapping("/admin/deals") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasRole('ADMIN')") @SecurityRequirement(name = "bearer")
    Created createDeal(@Valid @RequestBody DealService.DealRequest r) { return new Created(deals.create(r)); }

    @PatchMapping("/admin/deals/{id}") @PreAuthorize("hasRole('ADMIN')") @SecurityRequirement(name = "bearer")
    void toggleDeal(@PathVariable long id, @RequestBody ActiveToggle body) {
        deals.setActive(id, Boolean.TRUE.equals(body.active()));
    }

    @GetMapping("/admin/coupons") @PreAuthorize("hasAnyRole('ADMIN','STAFF')") @SecurityRequirement(name = "bearer")
    List<PromotionAdminService.CouponView> listCoupons() { return admin.listCoupons(); }

    @PostMapping("/admin/coupons") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasRole('ADMIN')") @SecurityRequirement(name = "bearer")
    void createCoupon(@Valid @RequestBody PromotionAdminService.CouponRequest r) { admin.createCoupon(r); }

    @PutMapping("/admin/coupons/{id}") @PreAuthorize("hasRole('ADMIN')") @SecurityRequirement(name = "bearer")
    void updateCoupon(@PathVariable long id, @Valid @RequestBody PromotionAdminService.CouponRequest r) { admin.updateCoupon(id, r); }

    @GetMapping("/admin/flash-sales") @PreAuthorize("hasAnyRole('ADMIN','STAFF')") @SecurityRequirement(name = "bearer")
    List<PromotionAdminService.FlashSaleAdminView> listFlash() { return admin.listFlashSales(); }

    @PostMapping("/admin/flash-sales") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasRole('ADMIN')") @SecurityRequirement(name = "bearer")
    Created createFlash(@Valid @RequestBody PromotionAdminService.FlashSaleRequest r) {
        return new Created(admin.createFlashSale(r));
    }

    @PatchMapping("/admin/flash-sales/{id}") @PreAuthorize("hasRole('ADMIN')") @SecurityRequirement(name = "bearer")
    void toggleFlash(@PathVariable long id, @RequestBody ActiveToggle body) {
        admin.setFlashSaleActive(id, Boolean.TRUE.equals(body.active()));
    }

    record Created(long id) {}

    record ActiveToggle(Boolean active) {}
}
