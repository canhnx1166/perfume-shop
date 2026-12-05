package vn.shop.perfume.inventory;

import java.util.List;
import java.util.Map;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.shop.perfume.shared.ApiException;
import vn.shop.perfume.shared.CurrentUser;
import vn.shop.perfume.shared.DbErrors;
import vn.shop.perfume.shared.OutOfStockException;

/**
 * Mọi thay đổi tồn kho đi qua đây. Giữ/trả/xuất bán gọi stored function trong PostgreSQL
 * (reserve_stock, release_stock, commit_sale – xem V3__db_functions.sql). Mỗi function là một
 * UPDATE có điều kiện nên khóa dòng và không bao giờ bán quá tồn kho dù nhiều request đồng thời.
 */
@Service
public class InventoryService {
    private final JdbcClient jdbc;
    private final ApplicationEventPublisher events;

    InventoryService(JdbcClient jdbc, ApplicationEventPublisher events) { this.jdbc = jdbc; this.events = events; }

    /** Giữ chỗ khi đặt đơn. Phải chạy trong transaction của đơn hàng. Thiếu hàng -> 409 OutOfStock. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void reserve(long variantId, String sku, int qty) {
        try {
            jdbc.sql("SELECT reserve_stock(:id, :q)").param("id", variantId).param("q", qty).query().singleRow();
        } catch (DataAccessException e) {
            if (DbErrors.OUT_OF_STOCK.equals(DbErrors.sqlState(e))) throw new OutOfStockException(sku);
            throw DbErrors.translate(e);
        }
    }

    /** Trả chỗ giữ khi hủy đơn chưa giao. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void release(long variantId, int qty, String orderCode) {
        try {
            jdbc.sql("SELECT release_stock(:id, :q)").param("id", variantId).param("q", qty).query().singleRow();
        } catch (DataAccessException e) {
            throw new IllegalStateException("Không trả được chỗ giữ cho variant " + variantId + " (đơn " + orderCode + "): "
                    + DbErrors.message(e), e);
        }
    }

    /** Xuất kho thật khi giao hàng: function commit_sale trừ stock + reserved và ghi movement SALE. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void commitSale(long variantId, int qty, String orderCode) {
        Map<String, Object> row;
        try {
            row = jdbc.sql("SELECT * FROM commit_sale(:id, :q, :ref, :by)").param("id", variantId).param("q", qty)
                    .param("ref", orderCode).param("by", CurrentUser.subject().orElse("system")).query().singleRow();
        } catch (DataAccessException e) {
            throw new IllegalStateException("Không xuất kho được variant " + variantId + " (đơn " + orderCode + "): "
                    + DbErrors.message(e), e);
        }
        int stock = ((Number) row.get("stock_qty")).intValue();
        int threshold = ((Number) row.get("low_stock_threshold")).intValue();
        if (stock <= threshold) {
            events.publishEvent(new LowStockDetected(variantId, (String) row.get("sku"), stock, threshold));
        }
    }

    public record ImportLine(String sku, int qty, long unitCost) {}

    /** Phiếu nhập: cộng tồn kho và cập nhật giá vốn bình quân gia quyền. */
    @Transactional
    public String importStock(List<ImportLine> lines, String note) {
        String ref = "PN" + System.currentTimeMillis();
        for (ImportLine l : lines) {
            if (l.qty() <= 0) throw ApiException.badRequest("Số lượng nhập phải > 0: " + l.sku());
            int n = jdbc.sql("""
                    UPDATE product_variants SET
                        cost_price = CASE WHEN stock_qty + :q = 0 THEN :c
                                          ELSE (cost_price * stock_qty + :c * :q) / (stock_qty + :q) END,
                        stock_qty = stock_qty + :q
                    WHERE sku = :sku
                    """).param("q", l.qty()).param("c", l.unitCost()).param("sku", l.sku().toUpperCase()).update();
            if (n != 1) throw ApiException.notFound("SKU " + l.sku());
            insertMovement(variantIdOf(l.sku()), l.qty(), "IMPORT", l.unitCost(), ref, note);
        }
        return ref;
    }

    /** Điều chỉnh kiểm kê (+/-). Không cho giảm xuống dưới số đang giữ chỗ. */
    @Transactional
    public void adjust(String sku, int delta, String note) {
        if (delta == 0) throw ApiException.badRequest("qtyChange phải khác 0");
        int n = jdbc.sql("""
                UPDATE product_variants SET stock_qty = stock_qty + :d
                WHERE sku = :sku AND stock_qty + :d >= reserved_qty
                """).param("d", delta).param("sku", sku.toUpperCase()).update();
        if (n != 1) throw ApiException.conflict("SKU không tồn tại hoặc tồn kho sau điều chỉnh nhỏ hơn số đang giữ cho đơn");
        insertMovement(variantIdOf(sku), delta, "ADJUST", null, null, note);
    }

    public record LowStockRow(String sku, String productName, int volumeMl, int stockQty, int reservedQty, int threshold) {}

    @Transactional(readOnly = true)
    public List<LowStockRow> lowStock() {
        // fn_low_stock(NULL): dùng ngưỡng riêng của từng biến thể
        return jdbc.sql("SELECT sku, product_name, volume_ml, stock_qty, reserved_qty, threshold FROM fn_low_stock(NULL)").query((rs, i) -> new LowStockRow(rs.getString(1), rs.getString(2), rs.getInt(3), rs.getInt(4),
                rs.getInt(5), rs.getInt(6))).list();
    }

    private long variantIdOf(String sku) {
        return jdbc.sql("SELECT id FROM product_variants WHERE sku = :s").param("s", sku.toUpperCase())
                .query(Long.class).single();
    }

    private void insertMovement(long variantId, int qty, String reason, Long unitCost, String ref, String note) {
        jdbc.sql("""
                INSERT INTO inventory_movements(variant_id, qty_change, reason, unit_cost, ref_id, note, created_by)
                VALUES (:v, :q, :r, :c, :ref, :note, :by)
                """).param("v", variantId).param("q", qty).param("r", reason).param("c", unitCost)
                .param("ref", ref).param("note", note).param("by", CurrentUser.subject().orElse("system")).update();
    }
}
