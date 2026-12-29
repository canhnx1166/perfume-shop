package vn.shop.perfume.review;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import vn.shop.perfume.shared.PageResponse;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Reviews")
class ReviewController {
    private final ReviewService svc;

    ReviewController(ReviewService svc) { this.svc = svc; }

    @GetMapping("/products/{slug}/reviews")
    @io.swagger.v3.oas.annotations.Operation(summary = "Đánh giá của sản phẩm. Lọc: rating=1..5, withMedia=true (có ảnh), withContent=true (có bình luận)")
    PageResponse<ReviewService.ReviewView> list(@PathVariable String slug, @RequestParam(required = false) Integer rating,
                                                @RequestParam(required = false) Boolean withMedia,
                                                @RequestParam(required = false) Boolean withContent,
                                                @RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "10") int size) {
        return svc.list(slug, rating, withMedia, withContent, page, size);
    }

    @PostMapping(path = "/reviews/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE) @ResponseStatus(HttpStatus.CREATED)
    @io.swagger.v3.oas.annotations.Operation(summary = "Tải ảnh cho đánh giá (≤3 MB). Cần đăng nhập, hoặc orderCode + phone của đơn đã giao")
    ReviewService.ImageUpload uploadImage(@RequestParam("file") MultipartFile file,
                                          @RequestParam(required = false) String orderCode,
                                          @RequestParam(required = false) String phone) throws IOException {
        return svc.uploadImage(file, orderCode, phone);
    }

    @PutMapping("/reviews/{id}/like") @SecurityRequirement(name = "bearer")
    @io.swagger.v3.oas.annotations.Operation(summary = "Bấm \"Hữu ích\" cho đánh giá")
    ReviewService.LikeState like(@PathVariable long id) { return svc.like(id, true); }

    @DeleteMapping("/reviews/{id}/like") @SecurityRequirement(name = "bearer")
    ReviewService.LikeState unlike(@PathVariable long id) { return svc.like(id, false); }

    @GetMapping("/products/{slug}/reviews/summary")
    ReviewService.ReviewSummary summary(@PathVariable String slug) { return svc.summary(slug); }

    @GetMapping("/products/{slug}/reviews/eligibility")
    ReviewService.Eligibility eligibility(@PathVariable String slug) { return svc.eligibility(slug); }

    @PostMapping("/products/{slug}/reviews") @ResponseStatus(HttpStatus.CREATED) @SecurityRequirement(name = "bearer")
    ReviewService.ReviewView create(@PathVariable String slug, @Valid @RequestBody ReviewService.ReviewRequest r) {
        return svc.create(slug, r);
    }

    @GetMapping("/me/reviewables") @SecurityRequirement(name = "bearer")
    @io.swagger.v3.oas.annotations.Operation(summary = "Sản phẩm trong đơn đã giao của tôi, kèm cờ đã đánh giá chưa")
    List<ReviewService.Reviewable> myReviewables() { return svc.myReviewables(); }

    @GetMapping("/orders/{code}/reviewables")
    @io.swagger.v3.oas.annotations.Operation(summary = "Khách vãng lai: sản phẩm của đơn đã giao (cần ?phone= khớp SĐT đặt hàng)")
    List<ReviewService.Reviewable> orderReviewables(@PathVariable String code, @RequestParam String phone) {
        return svc.orderReviewables(code, phone);
    }

    @PostMapping("/orders/{code}/reviews") @ResponseStatus(HttpStatus.CREATED)
    @io.swagger.v3.oas.annotations.Operation(summary = "Khách vãng lai đánh giá sản phẩm của đơn đã giao (xác thực bằng SĐT đặt hàng)")
    ReviewService.ReviewView createForOrder(@PathVariable String code, @Valid @RequestBody ReviewService.GuestReviewRequest r) {
        return svc.createForOrder(code, r);
    }

    @PostMapping("/reviews/{id}/comments") @ResponseStatus(HttpStatus.CREATED) @SecurityRequirement(name = "bearer")
    @io.swagger.v3.oas.annotations.Operation(summary = "Bình luận dưới đánh giá (cần đăng nhập; ADMIN/STAFF hiện là shop phản hồi)")
    ReviewService.CommentView comment(@PathVariable long id, @Valid @RequestBody ReviewService.CommentRequest r) {
        return svc.comment(id, r);
    }

    @DeleteMapping("/reviews/comments/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) @SecurityRequirement(name = "bearer")
    @io.swagger.v3.oas.annotations.Operation(summary = "Xóa bình luận của mình (ADMIN/STAFF xóa được mọi bình luận)")
    void deleteComment(@PathVariable long id) { svc.deleteComment(id); }

    @PatchMapping("/admin/review-comments/{id}") @PreAuthorize("hasAnyRole('ADMIN','STAFF')") @SecurityRequirement(name = "bearer")
    void approveComment(@PathVariable long id, @RequestBody Map<String, Boolean> body) {
        svc.setCommentApproved(id, Boolean.TRUE.equals(body.get("approved")));
    }

    @GetMapping("/admin/reviews") @PreAuthorize("hasAnyRole('ADMIN','STAFF')") @SecurityRequirement(name = "bearer")
    List<ReviewService.AdminReviewView> adminList() { return svc.adminList(); }

    @PatchMapping("/admin/reviews/{id}") @PreAuthorize("hasAnyRole('ADMIN','STAFF')") @SecurityRequirement(name = "bearer")
    void approve(@PathVariable long id, @RequestBody Map<String, Boolean> body) {
        svc.setApproved(id, Boolean.TRUE.equals(body.get("approved")));
    }
}
