package vn.shop.perfume.catalog;

/**
 * Nơi lưu file tĩnh (ảnh sản phẩm). Hiện có LocalStorageService (ổ đĩa, phục vụ tại /uploads/**);
 * MinIO/S3 chỉ cần thêm một implementation khác, phần upload/resize không đổi.
 */
public interface StorageService {
    /** Lưu file, trả về URL công khai (tương đối với site, ví dụ /uploads/products/abc-600.jpg). */
    String put(String key, byte[] data, String contentType);

    boolean delete(String key);

    /** Tên backend (local, minio...) để log/hiển thị. */
    String name();
}
