package vn.shop.perfume.catalog;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import vn.shop.perfume.shared.ApiException;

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
    static final long MAX_BYTES = 5L * 1024 * 1024;
    private final StorageService storage;
    private final ImageResizer resizer;

    ImageUploadController(StorageService storage, ImageResizer resizer) {
        this.storage = storage;
        this.resizer = resizer;
    }

    /** url = bản lớn (1200) để tương thích chỗ cũ; variants = 3 kích thước cho ảnh nhỏ/danh sách. */
    record UploadResult(String url, long size, Integer width, Integer height, Map<String, String> variants) {}

    @PostMapping(path = "/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    UploadResult upload(@RequestParam("file") MultipartFile file) throws IOException {
        if (file.isEmpty()) throw ApiException.badRequest("Chưa chọn file ảnh");
        if (file.getSize() > MAX_BYTES) throw ApiException.badRequest("Ảnh vượt quá 5 MB");
        byte[] data = file.getBytes();
        String ext = detect(Arrays.copyOf(data, Math.min(12, data.length)));
        if (ext == null) throw ApiException.badRequest("Chỉ nhận ảnh JPG, PNG, WebP hoặc GIF");
        String id = UUID.randomUUID().toString();

        if (ext.equals("webp") || ext.equals("gif")) {
            // WebP đã nén tốt, GIF có thể là ảnh động: giữ nguyên, không resize
            String url = storage.put("products/" + id + "." + ext, data, "image/" + ext);
            return new UploadResult(url, data.length, null, null, Map.of());
        }
        Map<String, String> variants = new LinkedHashMap<>();
        String[] names = {"thumb", "medium", "large"};
        long total = 0;
        ImageResizer.Rendition large = null;
        List<ImageResizer.Rendition> all = resizer.resize(data);
        for (int i = 0; i < all.size(); i++) {
            ImageResizer.Rendition r = all.get(i);
            variants.put(names[i], storage.put("products/" + id + "-" + r.size() + "." + r.ext(), r.data(), r.contentType()));
            total += r.data().length;
            large = r;
        }
        return new UploadResult(variants.get("large"), total, large.width(), large.height(), variants);
    }
    private static String detect(byte[] h) {
        if (h.length >= 3 && (h[0] & 0xFF) == 0xFF && (h[1] & 0xFF) == 0xD8 && (h[2] & 0xFF) == 0xFF) return "jpg";
        if (h.length >= 8 && Arrays.equals(Arrays.copyOf(h, 8), new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A})) return "png";
        if (h.length >= 12 && h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F' && h[8] == 'W' && h[9] == 'E' && h[10] == 'B' && h[11] == 'P') return "webp";
        if (h.length >= 6 && h[0] == 'G' && h[1] == 'I' && h[2] == 'F' && h[3] == '8') return "gif";
        return null;
    }
}
