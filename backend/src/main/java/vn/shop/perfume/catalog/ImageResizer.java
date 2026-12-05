package vn.shop.perfume.catalog;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import net.coobird.thumbnailator.Thumbnails;
import org.springframework.stereotype.Component;
import vn.shop.perfume.shared.ApiException;

/**
 * Tạo 3 kích thước ảnh bằng Thumbnailator: thumb 160, medium 600, large 1200 (cạnh dài, giữ tỉ lệ, không phóng to).
 * Định dạng ra: JPEG chất lượng 0.85; ảnh PNG có nền trong suốt giữ PNG.
 * WebP: Java thuần chưa có bộ GHI WebP ổn định (các thư viện hiện có đều gọi libwebp native),
 * nên chưa xuất WebP. Ảnh tải lên là WebP/GIF được giữ nguyên, không resize.
 */
@Component
class ImageResizer {
    static final int[] SIZES = {160, 600, 1200};
    static final int MAX_PIXELS = 40_000_000; // chặn "ảnh bom" (kích thước khai báo cực lớn)

    record Rendition(int size, String ext, String contentType, byte[] data, int width, int height) {}

    List<Rendition> resize(byte[] source) {
        checkDimensions(source);
        BufferedImage img;
        try {
            img = ImageIO.read(new ByteArrayInputStream(source));
        } catch (IOException e) {
            throw ApiException.badRequest("Không đọc được ảnh: " + e.getMessage());
        }
        if (img == null) throw ApiException.badRequest("Không đọc được ảnh");
        boolean alpha = img.getColorModel().hasAlpha();
        String format = alpha ? "png" : "jpg";
        List<Rendition> out = new ArrayList<>();
        for (int size : SIZES) {
            int longest = Math.max(img.getWidth(), img.getHeight());
            double scale = Math.min(1.0, (double) size / longest);
            try (ByteArrayOutputStream buf = new ByteArrayOutputStream()) {
                // đọc lại từ byte gốc để Thumbnailator xoay ảnh theo EXIF Orientation (ảnh chụp điện thoại)
                BufferedImage r = Thumbnails.of(new ByteArrayInputStream(source)).scale(scale).asBufferedImage();
                if (alpha) ImageIO.write(r, "png", buf);
                else Thumbnails.of(r).scale(1).outputFormat("jpg").outputQuality(0.85).toOutputStream(buf);
                out.add(new Rendition(size, format, alpha ? "image/png" : "image/jpeg", buf.toByteArray(), r.getWidth(), r.getHeight()));
            } catch (IOException e) {
                throw ApiException.badRequest("Không xử lý được ảnh: " + e.getMessage());
            }
        }
        return out;
    }

    private static void checkDimensions(byte[] source) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(source))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) throw ApiException.badRequest("Định dạng ảnh không hỗ trợ");
            ImageReader r = readers.next();
            try {
                r.setInput(in);
                long px = (long) r.getWidth(0) * r.getHeight(0);
                if (px > MAX_PIXELS) throw ApiException.badRequest("Ảnh quá lớn (tối đa 40 megapixel)");
            } finally {
                r.dispose();
            }
        } catch (IOException e) {
            throw ApiException.badRequest("Không đọc được ảnh: " + e.getMessage());
        }
    }
}
