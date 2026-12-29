package vn.shop.perfume.order;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.shop.perfume.catalog.VariantLookup;
import vn.shop.perfume.catalog.VariantLookup.VariantSnapshot;
import vn.shop.perfume.order.OrderDtos.*;
import vn.shop.perfume.shared.ApiException;
import vn.shop.perfume.shared.CurrentUser;

/**
 * Giỏ hàng lưu Postgres, khóa bằng UUID ngẫu nhiên (client giữ trong localStorage/cookie).
 * Giá luôn đọc lại từ catalog -> giỏ không bao giờ giữ giá cũ.
 */
@Service
@Transactional
public class CartService {
    static final int MAX_LINES = 20;
    private final JdbcClient jdbc;
    private final VariantLookup variants;

    CartService(JdbcClient jdbc, VariantLookup variants) { this.jdbc = jdbc; this.variants = variants; }

    public CartView create() {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO carts(id, user_id) VALUES (:id, :u)").param("id", id)
                .param("u", CurrentUser.id().orElse(null)).update();
        return new CartView(id, List.of(), 0, 0);
    }

    @Transactional(readOnly = true)
    public CartView get(UUID cartId) {
        ensureExists(cartId);
        record Row(long variantId, int qty) {}
        List<Row> rows = jdbc.sql("SELECT variant_id, qty FROM cart_items WHERE cart_id = :c ORDER BY id")
                .param("c", cartId).query((rs, i) -> new Row(rs.getLong(1), rs.getInt(2))).list();
        Map<Long, VariantSnapshot> snaps = variants.byIds(rows.stream().map(Row::variantId).toList()).stream()
                .collect(Collectors.toMap(VariantSnapshot::variantId, Function.identity()));
        List<CartLine> lines = new ArrayList<>();
        for (Row r : rows) {
            VariantSnapshot v = snaps.get(r.variantId());
            if (v == null) continue;
            lines.add(new CartLine(v.sku(), v.displayName(), v.productSlug(), v.brandSlug(), v.imageUrl(),
                    v.effectivePrice(), v.price(), v.flashPrice() != null, r.qty(), v.available(), v.sellable(),
                    v.effectivePrice() * r.qty()));
        }
        long subtotal = lines.stream().filter(CartLine::sellable).mapToLong(CartLine::lineTotal).sum();
        int qty = lines.stream().mapToInt(CartLine::qty).sum();
        return new CartView(cartId, lines, subtotal, qty);
    }

    public CartView addItem(UUID cartId, String sku, int qty) {
        ensureExists(cartId);
        VariantSnapshot v = sellable(sku);
        int lines = jdbc.sql("SELECT count(*) FROM cart_items WHERE cart_id = :c").param("c", cartId).query(Integer.class).single();
        if (lines >= MAX_LINES) throw ApiException.unprocessable("Giỏ hàng tối đa " + MAX_LINES + " dòng");
        jdbc.sql("""
                INSERT INTO cart_items(cart_id, variant_id, qty) VALUES (:c, :v, :q)
                ON CONFLICT (cart_id, variant_id) DO UPDATE SET qty = least(cart_items.qty + EXCLUDED.qty, 10)
                """).param("c", cartId).param("v", v.variantId()).param("q", qty).update();
        touch(cartId);
        return get(cartId);
    }

    public CartView setQty(UUID cartId, String sku, int qty) {
        ensureExists(cartId);
        VariantSnapshot v = find(sku);
        int n = jdbc.sql("UPDATE cart_items SET qty = :q WHERE cart_id = :c AND variant_id = :v")
                .param("q", qty).param("c", cartId).param("v", v.variantId()).update();
        if (n == 0) throw ApiException.notFound("Sản phẩm " + sku + " trong giỏ");
        touch(cartId);
        return get(cartId);
    }

    public CartView removeItem(UUID cartId, String sku) {
        ensureExists(cartId);
        VariantSnapshot v = find(sku);
        jdbc.sql("DELETE FROM cart_items WHERE cart_id = :c AND variant_id = :v").param("c", cartId).param("v", v.variantId()).update();
        touch(cartId);
        return get(cartId);
    }

    /** Dùng khi đặt đơn từ giỏ. */
    List<ItemRequest> itemsOf(UUID cartId) {
        ensureExists(cartId);
        return jdbc.sql("""
                SELECT v.sku, ci.qty FROM cart_items ci JOIN product_variants v ON v.id = ci.variant_id
                WHERE ci.cart_id = :c ORDER BY ci.id
                """).param("c", cartId).query((rs, i) -> new ItemRequest(rs.getString(1), rs.getInt(2))).list();
    }

    void removeItems(UUID cartId, Collection<String> skus) {
        jdbc.sql("DELETE FROM cart_items WHERE cart_id = :c AND variant_id IN (SELECT id FROM product_variants WHERE sku IN (:skus))")
                .param("c", cartId).param("skus", skus).update();
    }

    void clear(UUID cartId) {
        jdbc.sql("DELETE FROM cart_items WHERE cart_id = :c").param("c", cartId).update();
    }

    private VariantSnapshot find(String sku) {
        return variants.bySkus(List.of(sku.toUpperCase())).stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("SKU " + sku));
    }

    private VariantSnapshot sellable(String sku) {
        VariantSnapshot v = find(sku);
        if (!v.sellable()) throw ApiException.unprocessable("Sản phẩm " + sku + " hiện không bán");
        return v;
    }

    private void ensureExists(UUID cartId) {
        boolean exists = jdbc.sql("SELECT EXISTS(SELECT 1 FROM carts WHERE id = :c)").param("c", cartId)
                .query(Boolean.class).single();
        if (!exists) throw ApiException.notFound("Giỏ hàng");
    }

    private void touch(UUID cartId) {
        jdbc.sql("UPDATE carts SET updated_at = now() WHERE id = :c").param("c", cartId).update();
    }
}
