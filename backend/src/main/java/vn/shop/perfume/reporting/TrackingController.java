package vn.shop.perfume.reporting;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Nhận sự kiện truy cập ẩn danh từ cửa hàng (không cần đăng nhập, giới hạn 120 lần/phút/IP).
 * Không lưu IP; visitorId là UUID ngẫu nhiên trình duyệt tự sinh.
 */
@RestController
@RequestMapping("/api/v1/track")
@Tag(name = "Thống kê truy cập")
class TrackingController {
    private final TrackingService svc;

    TrackingController(TrackingService svc) { this.svc = svc; }

    record TrackRequest(@NotBlank @Pattern(regexp = "[A-Za-z0-9-]{8,40}") String visitorId,
                        @NotBlank @Pattern(regexp = "SESSION_START|PAGE_VIEW|PRODUCT_VIEW|ADD_TO_CART|BEGIN_CHECKOUT") String type,
                        @Size(max = 300) String path,
                        @Size(max = 220) String productSlug,
                        @Size(max = 500) String referrer,
                        @Size(max = 80) String utmSource,
                        @Size(max = 80) String utmMedium) {}

    @PostMapping
    ResponseEntity<Void> track(@Valid @RequestBody TrackRequest req) {
        svc.record(req);
        return ResponseEntity.noContent().build();
    }
}
