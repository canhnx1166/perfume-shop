package vn.shop.perfume.content;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.shop.perfume.order.ShippingProperties;

/**
 * Khối "thông tin shop" và "vận chuyển" ở trang chi tiết sản phẩm: số liệu thật lấy từ CSDL
 * (sản phẩm đang bán, lượt đánh giá, đã bán, ngày bắt đầu bán) + phí ship cấu hình ở app.shipping.
 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "Shop")
class ShopInfoController {
    private final JdbcClient jdbc;
    private final ShippingProperties shipping;

    ShopInfoController(JdbcClient jdbc, ShippingProperties shipping) { this.jdbc = jdbc; this.shipping = shipping; }

    record Shipping(long flatFee, long freeThreshold) {}
    record ShopInfo(int productCount, int ratingCount, Double ratingAvg, long soldCount, Instant joinedAt, Shipping shipping) {}

    @GetMapping("/shop")
    @Operation(summary = "Số liệu shop (sản phẩm, đánh giá, đã bán, ngày tham gia) + phí vận chuyển")
    ShopInfo info() {
        return jdbc.sql("""
                SELECT (SELECT count(*) FROM products WHERE status = 'PUBLISHED')::int,
                       (SELECT count(*) FROM reviews WHERE approved)::int,
                       (SELECT round(avg(rating)::numeric, 1) FROM reviews WHERE approved)::float8,
                       (SELECT coalesce(sum(oi.qty), 0) FROM order_items oi JOIN orders o ON o.id = oi.order_id
                        WHERE o.status <> 'CANCELLED')::bigint,
                       (SELECT min(created_at) FROM products)
                """).query((rs, i) -> new ShopInfo(rs.getInt(1), rs.getInt(2), (Double) rs.getObject(3), rs.getLong(4),
                        rs.getTimestamp(5) == null ? null : rs.getTimestamp(5).toInstant(),
                        new Shipping(shipping.flatFee(), shipping.freeThreshold()))).single();
    }
}
