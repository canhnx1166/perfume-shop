package vn.shop.perfume.catalog;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.IOException;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/**
 * Upload ảnh sản phẩm từ máy: JPG/PNG được tạo 3 kích thước (160/600/1200) rồi lưu qua StorageService
 * (mặc định ổ đĩa app.upload-dir, phục vụ tại /uploads/**).
 * Chỉ nhận JPEG/PNG/WebP/GIF (kiểm tra theo chữ ký file, không tin Content-Type); không nhận SVG để tránh XSS.
 */
@RestController
@RequestMapping("/api/v1/admin/uploads")
@PreAuthorize("hasAnyRole('ADMIN','STAFF')")
@SecurityRequirement(name = "bearer")
@Tag(name = "Catalog (admin)")
class ImageUploadController {
    static final long MAX_BYTES = ImageStore.MAX_BYTES;
    private final ImageStore images;

    ImageUploadController(ImageStore images) { this.images = images; }

    /** url = bản lớn (1200) để tương thích chỗ cũ; variants = 3 kích thước cho ảnh nhỏ/danh sách. */
    record UploadResult(String url, long size, Integer width, Integer height, Map<String, String> variants) {}

    @PostMapping(path = "/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    UploadResult upload(@RequestParam("file") MultipartFile file) throws IOException {
        ImageStore.Stored s = images.store("products", file, MAX_BYTES);
        return new UploadResult(s.url(), s.size(), s.width(), s.height(), s.variants());
    }
}
