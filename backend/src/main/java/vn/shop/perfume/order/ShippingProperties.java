package vn.shop.perfume.order;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Phí ship đồng giá (tự giao) + miễn phí từ ngưỡng. Thay bằng GHN/GHTK API khi cần. */
@ConfigurationProperties(prefix = "app.shipping")
public record ShippingProperties(long flatFee, long freeThreshold) {
    long feeFor(long subtotal) { return subtotal >= freeThreshold ? 0 : flatFee; }
}
