package vn.shop.perfume.catalog;

import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import vn.shop.perfume.shared.ApiException;

/**
 * Upload ảnh sản phẩm từ máy. File lưu ở {@code app.upload-dir}/products và được phục vụ tại /uploads/products/**.
 * Chỉ nhận JPEG/PNG/WebP/GIF (kiểm tra theo chữ ký file, không tin Content-Type); không nhận SVG để tránh XSS.
 */
@RestController
@RequestMapping("/api/v1/admin/uploads")
@PreAuthorize("hasAnyRole('ADMIN','STAFF')")
@SecurityRequirement(name = "bearer")
@Tag(name = "Catalog (admin)")
class ImageUploadController {
    static final long MAX_BYTES = 5L * 1024 * 1024;
    private final Path productDir;

    ImageUploadController(@Value("${app.upload-dir:uploads}") String uploadDir) throws IOException {
        this.productDir = Path.of(uploadDir).toAbsolutePath().normalize().resolve("products");
        Files.createDirectories(productDir);
    }

    record UploadResult(String url, long size) {}

    @PostMapping(path = "/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    UploadResult upload(@RequestParam("file") MultipartFile file) throws IOException {
        if (file.isEmpty()) throw ApiException.badRequest("Chưa chọn file ảnh");
        if (file.getSize() > MAX_BYTES) throw ApiException.badRequest("Ảnh vượt quá 5 MB");
        byte[] head;
        try (InputStream in = file.getInputStream()) { head = in.readNBytes(12); }
        String ext = detect(head);
        if (ext == null) throw ApiException.badRequest("Chỉ nhận ảnh JPG, PNG, WebP hoặc GIF");
        String name = UUID.randomUUID() + "." + ext;
        file.transferTo(productDir.resolve(name));
        return new UploadResult("/uploads/products/" + name, file.getSize());
    }

    private static String detect(byte[] h) {
        if (h.length >= 3 && (h[0] & 0xFF) == 0xFF && (h[1] & 0xFF) == 0xD8 && (h[2] & 0xFF) == 0xFF) return "jpg";
        if (h.length >= 8 && Arrays.equals(Arrays.copyOf(h, 8), new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A})) return "png";
        if (h.length >= 12 && h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F' && h[8] == 'W' && h[9] == 'E' && h[10] == 'B' && h[11] == 'P') return "webp";
        if (h.length >= 6 && h[0] == 'G' && h[1] == 'I' && h[2] == 'F' && h[3] == '8') return "gif";
        return null;
    }
}
