package vn.shop.perfume;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.shop.perfume.order.CartCleanupJob;
import vn.shop.perfume.shared.DbErrors;

/** Kiểm thử trực tiếp các stored function / procedure / trigger trong V3__db_functions.sql. */
class DbFunctionsIntegrationTest extends AbstractIntegrationTest {
    @Autowired JdbcClient jdbc;
    @Autowired PlatformTransactionManager txm;
    @Autowired CartCleanupJob cartCleanup;

    TransactionTemplate tx() { return new TransactionTemplate(txm); }

    static String uid() { return Long.toString(System.nanoTime(), 36).toUpperCase(); }

    /** Tạo biến thể mới (gắn vào sản phẩm có sẵn) với tồn kho cho trước. */
    long newVariant(int stock) {
        long productId = jdbc.sql("SELECT min(id) FROM products").query(Long.class).single();
        return jdbc.sql("""
                INSERT INTO product_variants(product_id, sku, volume_ml, type, price, cost_price, stock_qty, low_stock_threshold)
                VALUES (:p, :sku, 10, 'DECANT', 100000, 60000, :s, 1) RETURNING id
                """).param("p", productId).param("sku", "FN-" + uid()).param("s", stock).query(Long.class).single();
    }

    int reserved(long variantId) {
        return jdbc.sql("SELECT reserved_qty FROM product_variants WHERE id = :id").param("id", variantId).query(Integer.class).single();
    }

    void call(String sql, Object... params) {
        tx().executeWithoutResult(s -> {
            var spec = jdbc.sql(sql);
            for (int i = 0; i < params.length; i++) spec = spec.param(i + 1, params[i]);
            spec.query().listOfRows();
        });
    }

    String stateOf(Runnable r) {
        try { r.run(); return null; } catch (DataAccessException e) { return DbErrors.sqlState(e); }
    }

    @Test
    void reserveAndReleaseStock() {
        long v = newVariant(2);
        call("SELECT reserve_stock(?, ?)", v, 2);
        assertThat(reserved(v)).isEqualTo(2);

        // thiếu hàng -> PS001 với thông điệp tiếng Việt, không thay đổi dữ liệu
        assertThatThrownBy(() -> call("SELECT reserve_stock(?, ?)", v, 1))
                .isInstanceOf(DataAccessException.class)
                .satisfies(e -> {
                    assertThat(DbErrors.sqlState(e)).isEqualTo(DbErrors.OUT_OF_STOCK);
                    assertThat(DbErrors.message(e)).startsWith("Không đủ hàng");
                });
        assertThat(reserved(v)).isEqualTo(2);

        call("SELECT release_stock(?, ?)", v, 2);
        assertThat(reserved(v)).isZero();
        assertThat(stateOf(() -> call("SELECT release_stock(?, ?)", v, 1))).isEqualTo(DbErrors.STOCK_INVARIANT);
    }

    @Test
    void concurrentReservationsNeverOversell() throws Exception {
        long v = newVariant(3);
        int threads = 12;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger(), outOfStock = new AtomicInteger();
        List<Future<?>> fs = new java.util.ArrayList<>();
        for (int i = 0; i < threads; i++) {
            fs.add(pool.submit(() -> {
                start.await();
                String st = stateOf(() -> call("SELECT reserve_stock(?, ?)", v, 1));
                if (st == null) ok.incrementAndGet(); else if (st.equals(DbErrors.OUT_OF_STOCK)) outOfStock.incrementAndGet();
                return null;
            }));
        }
        start.countDown();
        for (var f : fs) f.get(30, TimeUnit.SECONDS);
        pool.shutdown();
        assertThat(ok.get()).isEqualTo(3);
        assertThat(outOfStock.get()).isEqualTo(threads - 3);
        assertThat(reserved(v)).isEqualTo(3);
    }

    @Test
    void flashSaleQuotaClaimAndRelease() {
        long v = newVariant(10);
        long saleId = jdbc.sql("INSERT INTO flash_sales(name, starts_at, ends_at) VALUES ('FN test', now() - interval '1 hour', now() + interval '1 hour') RETURNING id")
                .query(Long.class).single();
        long item = jdbc.sql("INSERT INTO flash_sale_items(flash_sale_id, variant_id, sale_price, quota) VALUES (:s, :v, 50000, 2) RETURNING id")
                .param("s", saleId).param("v", v).query(Long.class).single();

        assertThat(claimFlash(item, 2)).isTrue();
        assertThat(claimFlash(item, 1)).isFalse();          // hết suất -> false, không ném lỗi
        call("SELECT release_flash_sale_quota(?, ?)", item, 1);
        assertThat(claimFlash(item, 1)).isTrue();
        assertThat(jdbc.sql("SELECT sold_qty FROM flash_sale_items WHERE id = :i").param("i", item).query(Integer.class).single()).isEqualTo(2);

        // hết giờ -> false
        jdbc.sql("UPDATE flash_sales SET ends_at = now() - interval '1 minute', starts_at = now() - interval '2 hour' WHERE id = :s").param("s", saleId).update();
        call("SELECT release_flash_sale_quota(?, ?)", item, 2);
        assertThat(claimFlash(item, 1)).isFalse();
    }

    boolean claimFlash(long item, int qty) {
        return tx().execute(s -> jdbc.sql("SELECT claim_flash_sale_quota(:i, :q)").param("i", item).param("q", qty).query(Boolean.class).single());
    }

    @Test
    void couponClaimCheckAndRelease() {
        String code = "FN" + uid();
        jdbc.sql("""
                INSERT INTO coupons(code, description, type, value, min_subtotal, max_discount, usage_limit, once_per_customer)
                VALUES (:c, 'test', 'PERCENT', 10, 100000, 30000, 1, TRUE)
                """).param("c", code).update();

        // check_coupon không ném lỗi: trả error_message
        assertThat(couponError(code, 50_000)).startsWith("Đơn tối thiểu 100.000đ");
        assertThat(couponError("KHONG-CO-" + code, 500_000)).isEqualTo("Mã giảm giá không tồn tại");
        assertThat(couponError(code, 500_000)).isNull();

        long discount = tx().execute(s -> jdbc.sql("SELECT discount FROM claim_coupon(:c, '0901234567', 500000)")
                .param("c", code.toLowerCase()).query(Long.class).single());
        assertThat(discount).isEqualTo(30_000);           // 10% của 500k = 50k, trần 30k

        // hết lượt -> PS002
        assertThatThrownBy(() -> call("SELECT * FROM claim_coupon(?, '0907654321', 500000)", code))
                .satisfies(e -> {
                    assertThat(DbErrors.sqlState(e)).isEqualTo(DbErrors.COUPON_REJECTED);
                    assertThat(DbErrors.message(e)).isEqualTo("Mã giảm giá đã hết lượt sử dụng");
                });

        // ghi nhận lượt dùng cho 1 đơn rồi hủy -> release_coupon trả lượt
        long orderId = insertOrder("NEW", 500_000, 30_000, LocalDate.now(), null);
        jdbc.sql("INSERT INTO coupon_usages(coupon_id, order_id, phone) SELECT id, :o, '0901234567' FROM coupons WHERE code = :c")
                .param("o", orderId).param("c", code).update();
        assertThat(couponError(code, 500_000)).isEqualTo("Mã giảm giá đã hết lượt sử dụng");
        int released = tx().execute(s -> jdbc.sql("SELECT release_coupon(:o)").param("o", orderId).query(Integer.class).single());
        assertThat(released).isEqualTo(1);
        assertThat(jdbc.sql("SELECT used_count FROM coupons WHERE code = :c").param("c", code).query(Integer.class).single()).isZero();
        assertThat(couponError(code, 500_000)).isNull();
    }

    String couponError(String code, long subtotal) {
        return jdbc.sql("SELECT error_message FROM check_coupon(:c, '0901234567', :s)").param("c", code).param("s", subtotal)
                .query(String.class).list().getFirst();   // NULL = mã dùng được (single() không nhận null)
    }

    /** Đơn tối thiểu cho báo cáo; createdAt = 10h sáng giờ VN của ngày cho trước. */
    long insertOrder(String status, long total, long discount, LocalDate day, Long variantId) {
        long id = jdbc.sql("""
                INSERT INTO orders(code, status, subtotal, discount, total, payment_method, payment_status, idempotency_key,
                                   request_hash, customer_name, customer_phone, shipping_address, created_at)
                VALUES (:code, :st, :t, :d, :t - :d, 'COD', 'UNPAID', :k, 'x', 'Test', '0900000000', '{}'::jsonb,
                        (:day::timestamp + interval '10 hour') AT TIME ZONE 'Asia/Ho_Chi_Minh')
                RETURNING id
                """).param("code", "FN" + uid()).param("st", status).param("t", total).param("d", discount)
                .param("k", UUID.randomUUID().toString()).param("day", day).query(Long.class).single();
        if (variantId != null) {
            jdbc.sql("""
                    INSERT INTO order_items(order_id, variant_id, sku_snapshot, product_name_snapshot, unit_price, cost_price_snapshot, qty)
                    SELECT :o, id, sku, 'SP báo cáo ' || sku, :p, 60000, 2 FROM product_variants WHERE id = :v
                    """).param("o", id).param("p", total / 2).param("v", variantId).update();
        }
        return id;
    }

    @Test
    void reportFunctionsSkipCancelledOrders() {
        // ngày ngẫu nhiên trong quá khứ để không lẫn dữ liệu của test khác
        LocalDate day = LocalDate.of(2001, 1, 1).plusDays(ThreadLocalRandom.current().nextInt(7000));
        long v = newVariant(0);
        insertOrder("DELIVERED", 400_000, 20_000, day, v);   // doanh thu 380k, lãi gộp (200k-60k)*2 - 20k = 260k
        insertOrder("CANCELLED", 900_000, 0, day, v);       // không tính

        var rows = jdbc.sql("SELECT day, revenue, orders, gross_profit FROM fn_revenue_by_day(:f, :t)")
                .param("f", day).param("t", day.plusDays(1)).query().listOfRows();
        assertThat(rows).hasSize(2);
        assertThat(((Number) rows.get(0).get("revenue")).longValue()).isEqualTo(380_000);
        assertThat(((Number) rows.get(0).get("orders")).longValue()).isEqualTo(1);
        assertThat(((Number) rows.get(0).get("gross_profit")).longValue()).isEqualTo(260_000);
        assertThat(((Number) rows.get(1).get("revenue")).longValue()).isZero();

        var top = jdbc.sql("SELECT sku, qty, revenue FROM fn_top_products(:f, :f, 5)").param("f", day).query().listOfRows();
        assertThat(top).hasSize(1);
        assertThat(((Number) top.getFirst().get("qty")).longValue()).isEqualTo(2);
        assertThat(((Number) top.getFirst().get("revenue")).longValue()).isEqualTo(400_000);

        String sku = jdbc.sql("SELECT sku FROM product_variants WHERE id = :v").param("v", v).query(String.class).single();
        assertThat(jdbc.sql("SELECT sku FROM fn_low_stock(NULL)").query(String.class).list()).contains(sku);
        assertThat(jdbc.sql("SELECT count(*) FROM fn_low_stock(-1)").query(Long.class).single()).isZero();
    }

    @Test
    void cleanupProcedureDeletesOnlyOldGuestCarts() {
        UUID old1 = UUID.randomUUID(), old2 = UUID.randomUUID(), fresh = UUID.randomUUID();
        for (UUID id : List.of(old1, old2)) {
            jdbc.sql("INSERT INTO carts(id, created_at, updated_at) VALUES (:id, now() - interval '40 days', now() - interval '40 days')")
                    .param("id", id).update();
        }
        jdbc.sql("INSERT INTO carts(id) VALUES (:id)").param("id", fresh).update();

        int deleted = cartCleanup.cleanup(30, 1);        // lô 1 dòng -> chạy vòng lặp COMMIT nhiều lần
        assertThat(deleted).isGreaterThanOrEqualTo(2);
        assertThat(jdbc.sql("SELECT count(*) FROM carts WHERE id IN (:a, :b)").param("a", old1).param("b", old2).query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM carts WHERE id = :f").param("f", fresh).query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void updatedAtTriggerBumpsTimestamp() {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO carts(id, created_at, updated_at) VALUES (:id, now() - interval '5 days', now() - interval '5 days')")
                .param("id", id).update();
        jdbc.sql("UPDATE carts SET user_id = NULL WHERE id = :id").param("id", id).update();   // không tự set updated_at
        boolean recent = jdbc.sql("SELECT updated_at > now() - interval '1 minute' FROM carts WHERE id = :id")
                .param("id", id).query(Boolean.class).single();
        assertThat(recent).isTrue();
        List<String> triggers = jdbc.sql("SELECT tgname FROM pg_trigger WHERE tgname LIKE 'trg_%_updated_at'").query(String.class).list();
        assertThat(triggers).contains("trg_orders_updated_at", "trg_products_updated_at", "trg_brands_updated_at", "trg_carts_updated_at");
    }
}
