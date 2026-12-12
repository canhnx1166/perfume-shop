package vn.shop.perfume.catalog;

import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import vn.shop.perfume.shared.ApiException;

/**
 * Kiểm tra + resize + lưu ảnh tải lên (dùng chung cho ảnh sản phẩm và ảnh trong đánh giá của khách).
 * Chỉ nhận JPEG/PNG/WebP/GIF (kiểm tra theo chữ ký file, không tin Content-Type); không nhận SVG để tránh XSS.
 * JPG/PNG được tạo 3 kích thước 160/600/1200; WebP/GIF giữ nguyên.
 */
@Service
public class ImageStore {
    public static final long MAX_BYTES = 5L * 1024 * 1024;
    private final StorageService storage;
    private final ImageResizer resizer;

    ImageStore(StorageService storage, ImageResizer resizer) {
        this.storage = storage;
        this.resizer = resizer;
    }

    /** url = bản lớn (1200); variants = thumb/medium/large (trống với WebP/GIF). */
    public record Stored(String url, long size, Integer width, Integer height, Map<String, String> variants) {}

    /** folder: thư mục con trong kho ảnh, ví dụ "products" hoặc "reviews". */
    public Stored store(String folder, MultipartFile file, long maxBytes) throws IOException {
        if (file == null || file.isEmpty()) throw ApiException.badRequest("Chưa chọn file ảnh");
        if (file.getSize() > maxBytes) throw ApiException.badRequest("Ảnh vượt quá " + (maxBytes / 1024 / 1024) + " MB");
        byte[] data = file.getBytes();
        String ext = detect(Arrays.copyOf(data, Math.min(12, data.length)));
        if (ext == null) throw ApiException.badRequest("Chỉ nhận ảnh JPG, PNG, WebP hoặc GIF");
        String id = UUID.randomUUID().toString();

        if (ext.equals("webp") || ext.equals("gif")) {
            String url = storage.put(folder + "/" + id + "." + ext, data, "image/" + ext);
            return new Stored(url, data.length, null, null, Map.of());
        }
        Map<String, String> variants = new LinkedHashMap<>();
        String[] names = {"thumb", "medium", "large"};
        long total = 0;
        ImageResizer.Rendition large = null;
        List<ImageResizer.Rendition> all = resizer.resize(data);
        for (int i = 0; i < all.size(); i++) {
            ImageResizer.Rendition r = all.get(i);
            variants.put(names[i], storage.put(folder + "/" + id + "-" + r.size() + "." + r.ext(), r.data(), r.contentType()));
            total += r.data().length;
            large = r;
        }
        return new Stored(variants.get("large"), total, large.width(), large.height(), variants);
    }

    static String detect(byte[] h) {
        if (h.length >= 3 && (h[0] & 0xFF) == 0xFF && (h[1] & 0xFF) == 0xD8 && (h[2] & 0xFF) == 0xFF) return "jpg";
        if (h.length >= 8 && Arrays.equals(Arrays.copyOf(h, 8), new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A})) return "png";
        if (h.length >= 12 && h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F' && h[8] == 'W' && h[9] == 'E' && h[10] == 'B' && h[11] == 'P') return "webp";
        if (h.length >= 6 && h[0] == 'G' && h[1] == 'I' && h[2] == 'F' && h[3] == '8') return "gif";
        return null;
    }
}
