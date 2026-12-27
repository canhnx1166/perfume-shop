package vn.shop.perfume.auth;

import java.net.URI;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * origins: địa chỉ web được phép dùng Passkey. rpId: tên miền mà Passkey gắn vào, để trống thì lấy host của origin đầu tiên.
 * Đổi rpId là mọi Passkey đã tạo không dùng được nữa.
 */
@ConfigurationProperties(prefix = "app.passkey")
record PasskeyProperties(String rpId, List<String> origins) {
    PasskeyProperties {
        if (origins == null || origins.isEmpty()) throw new IllegalStateException("app.passkey.origins không được trống");
        origins = origins.stream().map(o -> o.strip().replaceAll("/+$", "")).toList();
        if (rpId == null || rpId.isBlank()) rpId = URI.create(origins.getFirst()).getHost();
    }
}
