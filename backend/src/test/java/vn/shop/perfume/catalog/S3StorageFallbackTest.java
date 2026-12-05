package vn.shop.perfume.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** MinIO tắt: upload ảnh vẫn thành công, ảnh lưu tạm trên ổ đĩa và có URL /uploads/... */
class S3StorageFallbackTest {
    @Test
    void storesLocallyWhenMinioDown(@TempDir Path dir) throws Exception {
        var local = new LocalStorageService(dir.toString());
        try (var s3 = new S3StorageService("http://127.0.0.1:1", "u", "p", "perfume-images", "/media", local)) {
            String url = s3.put("products/x-160.jpg", new byte[] {1, 2, 3}, "image/jpeg");
            assertThat(url).isEqualTo("/uploads/products/x-160.jpg");
            assertThat(Files.readAllBytes(dir.resolve("products/x-160.jpg"))).containsExactly(1, 2, 3);
        }
    }
}
