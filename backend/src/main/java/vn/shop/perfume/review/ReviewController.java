package vn.shop.perfume.review;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import vn.shop.perfume.shared.PageResponse;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Reviews")
class ReviewController {
    private final ReviewService svc;

    ReviewController(ReviewService svc) { this.svc = svc; }

    @GetMapping("/products/{slug}/reviews")
    PageResponse<ReviewService.ReviewView> list(@PathVariable String slug, @RequestParam(required = false) Integer rating,
                                                @RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "10") int size) {
        return svc.list(slug, rating, page, size);
    }

    @GetMapping("/products/{slug}/reviews/summary")
    ReviewService.ReviewSummary summary(@PathVariable String slug) { return svc.summary(slug); }

    @GetMapping("/products/{slug}/reviews/eligibility")
    ReviewService.Eligibility eligibility(@PathVariable String slug) { return svc.eligibility(slug); }

    @PostMapping("/products/{slug}/reviews") @ResponseStatus(HttpStatus.CREATED) @SecurityRequirement(name = "bearer")
    ReviewService.ReviewView create(@PathVariable String slug, @Valid @RequestBody ReviewService.ReviewRequest r) {
        return svc.create(slug, r);
    }

    @GetMapping("/admin/reviews") @PreAuthorize("hasAnyRole('ADMIN','STAFF')") @SecurityRequirement(name = "bearer")
    List<ReviewService.AdminReviewView> adminList() { return svc.adminList(); }

    @PatchMapping("/admin/reviews/{id}") @PreAuthorize("hasAnyRole('ADMIN','STAFF')") @SecurityRequirement(name = "bearer")
    void approve(@PathVariable long id, @RequestBody Map<String, Boolean> body) {
        svc.setApproved(id, Boolean.TRUE.equals(body.get("approved")));
    }
}
