-- =====================================================================
-- V3: Stored functions / procedure / trigger trong PostgreSQL.
-- Backend gọi bằng JdbcClient (SELECT fn(...), SELECT * FROM fn(...), CALL sp(...)).
-- Mã lỗi riêng (SQLSTATE lớp "PS"), backend map sang HTTP:
--   PS001 không đủ hàng (409)          PS002 mã giảm giá không dùng được (422)
--   PS003 sai lệch dữ liệu kho (500)   PS004 không tìm thấy (404)
-- Tất cả CREATE OR REPLACE để chạy lại an toàn.
-- =====================================================================

-- ---------------------------------------------------------------------
-- Kho: giữ / trả / xuất bán. Mỗi hàm là 1 UPDATE có điều kiện -> khóa dòng,
-- không bao giờ bán vượt tồn dù nhiều giao dịch chạy đồng thời.
-- Giữ/trả chỗ KHÔNG ghi inventory_movements vì stock_qty không đổi;
-- chỉ xuất bán (commit_sale) mới ghi movement SALE.
-- ---------------------------------------------------------------------
CREATE OR REPLACE FUNCTION reserve_stock(p_variant_id BIGINT, p_qty INT)
RETURNS VOID LANGUAGE plpgsql AS $$
DECLARE v_sku TEXT;
BEGIN
    IF p_qty IS NULL OR p_qty <= 0 THEN
        RAISE EXCEPTION 'Số lượng phải > 0' USING ERRCODE = '22023';
    END IF;
    UPDATE product_variants SET reserved_qty = reserved_qty + p_qty
     WHERE id = p_variant_id AND active AND stock_qty - reserved_qty >= p_qty
    RETURNING sku INTO v_sku;
    IF NOT FOUND THEN
        SELECT sku INTO v_sku FROM product_variants WHERE id = p_variant_id;
        RAISE EXCEPTION 'Không đủ hàng: %', coalesce(v_sku, p_variant_id::text)
            USING ERRCODE = 'PS001', DETAIL = coalesce(v_sku, '');
    END IF;
END $$;
COMMENT ON FUNCTION reserve_stock(BIGINT, INT) IS 'Giữ chỗ tồn kho khi đặt đơn; thiếu hàng -> SQLSTATE PS001';

CREATE OR REPLACE FUNCTION release_stock(p_variant_id BIGINT, p_qty INT)
RETURNS VOID LANGUAGE plpgsql AS $$
BEGIN
    UPDATE product_variants SET reserved_qty = reserved_qty - p_qty
     WHERE id = p_variant_id AND reserved_qty >= p_qty;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'reserved_qty sẽ âm cho variant %', p_variant_id USING ERRCODE = 'PS003';
    END IF;
END $$;
COMMENT ON FUNCTION release_stock(BIGINT, INT) IS 'Trả chỗ giữ khi hủy đơn chưa giao';

-- Xuất kho thật khi giao: trừ stock + reserved, ghi movement SALE, trả về tồn còn lại để backend báo sắp hết.
CREATE OR REPLACE FUNCTION commit_sale(p_variant_id BIGINT, p_qty INT, p_ref TEXT, p_by TEXT)
RETURNS TABLE (sku TEXT, stock_qty INT, low_stock_threshold INT) LANGUAGE plpgsql AS $$
DECLARE v_sku TEXT; v_stock INT; v_threshold INT;
BEGIN
    UPDATE product_variants v SET stock_qty = v.stock_qty - p_qty, reserved_qty = v.reserved_qty - p_qty
     WHERE v.id = p_variant_id AND v.reserved_qty >= p_qty AND v.stock_qty >= p_qty
    RETURNING v.sku, v.stock_qty, v.low_stock_threshold INTO v_sku, v_stock, v_threshold;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Không xuất kho được variant % (đơn %)', p_variant_id, p_ref USING ERRCODE = 'PS003';
    END IF;
    INSERT INTO inventory_movements(variant_id, qty_change, reason, ref_id, created_by)
    VALUES (p_variant_id, -p_qty, 'SALE', p_ref, p_by);
    RETURN QUERY SELECT v_sku, v_stock, v_threshold;
END $$;

-- ---------------------------------------------------------------------
-- Flash sale: giành / trả suất. Trả FALSE (không ném lỗi) khi hết suất hoặc
-- ngoài khung giờ để đơn vẫn đặt được với giá thường.
-- ---------------------------------------------------------------------
CREATE OR REPLACE FUNCTION claim_flash_sale_quota(p_item_id BIGINT, p_qty INT)
RETURNS BOOLEAN LANGUAGE plpgsql AS $$
BEGIN
    UPDATE flash_sale_items fi SET sold_qty = fi.sold_qty + p_qty
      FROM flash_sales fs
     WHERE fi.id = p_item_id AND fs.id = fi.flash_sale_id AND fs.active
       AND now() >= fs.starts_at AND now() < fs.ends_at
       AND fi.sold_qty + p_qty <= fi.quota;
    RETURN FOUND;
END $$;

CREATE OR REPLACE FUNCTION release_flash_sale_quota(p_item_id BIGINT, p_qty INT)
RETURNS VOID LANGUAGE sql AS $$
    UPDATE flash_sale_items SET sold_qty = greatest(sold_qty - p_qty, 0) WHERE id = p_item_id;
$$;

-- ---------------------------------------------------------------------
-- Mã giảm giá.
-- check_coupon: chỉ kiểm tra + tính tiền giảm, KHÔNG ném lỗi (trả error_message)
--   để màn báo giá dùng được trong transaction chỉ đọc.
-- claim_coupon: khóa (mã, SĐT) + khóa dòng coupon, kiểm tra lại rồi tăng used_count;
--   lỗi -> SQLSTATE PS002 với thông điệp tiếng Việt.
-- release_coupon: hủy đơn -> xóa coupon_usages của đơn và trả lượt.
-- ---------------------------------------------------------------------
CREATE OR REPLACE FUNCTION normalize_phone(p TEXT)
RETURNS TEXT LANGUAGE sql IMMUTABLE AS $$
    SELECT CASE WHEN d LIKE '+84%' THEN '0' || substr(d, 4) ELSE d END
      FROM (SELECT regexp_replace(p, '[^0-9+]', '', 'g') AS d) x;
$$;

CREATE OR REPLACE FUNCTION check_coupon(p_code TEXT, p_phone TEXT, p_subtotal BIGINT)
RETURNS TABLE (coupon_id BIGINT, code TEXT, description TEXT, discount BIGINT, error_message TEXT)
LANGUAGE plpgsql STABLE AS $$
DECLARE c coupons%ROWTYPE; d BIGINT;
BEGIN
    SELECT * INTO c FROM coupons WHERE coupons.code = upper(trim(p_code));
    IF NOT FOUND THEN
        RETURN QUERY SELECT NULL::BIGINT, upper(trim(p_code)), NULL::TEXT, 0::BIGINT, 'Mã giảm giá không tồn tại'::TEXT; RETURN;
    END IF;
    IF NOT c.active OR now() < c.starts_at OR (c.ends_at IS NOT NULL AND now() >= c.ends_at) THEN
        RETURN QUERY SELECT c.id, c.code::text, c.description::text, 0::BIGINT, 'Mã giảm giá đã hết hạn hoặc chưa bắt đầu'::TEXT; RETURN;
    END IF;
    IF c.usage_limit IS NOT NULL AND c.used_count >= c.usage_limit THEN
        RETURN QUERY SELECT c.id, c.code::text, c.description::text, 0::BIGINT, 'Mã giảm giá đã hết lượt sử dụng'::TEXT; RETURN;
    END IF;
    IF p_subtotal < c.min_subtotal THEN
        RETURN QUERY SELECT c.id, c.code::text, c.description::text, 0::BIGINT,
            ('Đơn tối thiểu ' || replace(to_char(c.min_subtotal, 'FM999,999,999,999'), ',', '.') || 'đ để dùng mã này')::TEXT; RETURN;
    END IF;
    IF c.once_per_customer AND coalesce(trim(p_phone), '') <> ''
       AND EXISTS (SELECT 1 FROM coupon_usages u WHERE u.coupon_id = c.id AND u.phone = normalize_phone(p_phone)) THEN
        RETURN QUERY SELECT c.id, c.code::text, c.description::text, 0::BIGINT, ('Số điện thoại này đã dùng mã ' || c.code)::TEXT; RETURN;
    END IF;
    d := CASE WHEN c.type = 'PERCENT' THEN p_subtotal * c.value / 100 ELSE c.value END;
    IF c.max_discount IS NOT NULL THEN d := least(d, c.max_discount); END IF;
    RETURN QUERY SELECT c.id, c.code::text, c.description::text, least(d, p_subtotal), NULL::TEXT;
END $$;

CREATE OR REPLACE FUNCTION claim_coupon(p_code TEXT, p_phone TEXT, p_subtotal BIGINT)
RETURNS TABLE (coupon_id BIGINT, code TEXT, description TEXT, discount BIGINT)
LANGUAGE plpgsql AS $$
DECLARE r RECORD;
BEGIN
    -- Hai đơn song song cùng SĐT không cùng qua được kiểm tra "1 lần / khách"
    PERFORM pg_advisory_xact_lock(hashtext(upper(trim(p_code)) || '|' || coalesce(normalize_phone(p_phone), '')));
    -- Khóa dòng coupon để kiểm tra used_count và tăng nó là một bước
    PERFORM 1 FROM coupons WHERE coupons.code = upper(trim(p_code)) FOR UPDATE;
    SELECT * INTO r FROM check_coupon(p_code, p_phone, p_subtotal);
    IF r.error_message IS NOT NULL THEN
        RAISE EXCEPTION '%', r.error_message USING ERRCODE = 'PS002';
    END IF;
    UPDATE coupons SET used_count = used_count + 1
     WHERE id = r.coupon_id AND (usage_limit IS NULL OR used_count < usage_limit);
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Mã giảm giá đã hết lượt sử dụng' USING ERRCODE = 'PS002';
    END IF;
    RETURN QUERY SELECT r.coupon_id, r.code, r.description, r.discount;
END $$;

CREATE OR REPLACE FUNCTION release_coupon(p_order_id BIGINT)
RETURNS INT LANGUAGE plpgsql AS $$
DECLARE n INT;
BEGIN
    WITH del AS (DELETE FROM coupon_usages WHERE order_id = p_order_id RETURNING coupon_id),
         upd AS (UPDATE coupons c SET used_count = greatest(c.used_count - x.cnt, 0)
                   FROM (SELECT coupon_id, count(*)::int AS cnt FROM del GROUP BY coupon_id) x
                  WHERE c.id = x.coupon_id RETURNING 1)
    SELECT count(*) INTO n FROM upd;
    RETURN n;
END $$;

-- ---------------------------------------------------------------------
-- Báo cáo (ngày theo giờ Việt Nam, bỏ đơn CANCELLED).
-- ---------------------------------------------------------------------
CREATE OR REPLACE FUNCTION fn_revenue_by_day(p_from DATE, p_to DATE)
RETURNS TABLE (day DATE, revenue BIGINT, orders BIGINT, gross_profit BIGINT)
LANGUAGE sql STABLE AS $$
    WITH o AS (
        SELECT id, total, discount, (created_at AT TIME ZONE 'Asia/Ho_Chi_Minh')::date AS d
          FROM orders
         WHERE status <> 'CANCELLED'
           AND created_at >= (p_from::timestamp AT TIME ZONE 'Asia/Ho_Chi_Minh')
           AND created_at <  ((p_to + 1)::timestamp AT TIME ZONE 'Asia/Ho_Chi_Minh')
    ), margin AS (
        SELECT o.d, sum((oi.unit_price - oi.cost_price_snapshot) * oi.qty) AS m
          FROM o JOIN order_items oi ON oi.order_id = o.id GROUP BY o.d
    )
    SELECT g.day::date,
           coalesce(sum(o.total), 0)::bigint,
           count(o.id)::bigint,
           (coalesce(max(margin.m), 0) - coalesce(sum(o.discount), 0))::bigint
      FROM generate_series(p_from, p_to, interval '1 day') AS g(day)
      LEFT JOIN o ON o.d = g.day::date
      LEFT JOIN margin ON margin.d = g.day::date
     GROUP BY g.day ORDER BY g.day;
$$;

CREATE OR REPLACE FUNCTION fn_top_products(p_from DATE, p_to DATE, p_limit INT DEFAULT 10)
RETURNS TABLE (product_name TEXT, sku TEXT, qty BIGINT, revenue BIGINT)
LANGUAGE sql STABLE AS $$
    SELECT oi.product_name_snapshot::text, oi.sku_snapshot::text, sum(oi.qty)::bigint, sum(oi.unit_price * oi.qty)::bigint
      FROM order_items oi JOIN orders o ON o.id = oi.order_id
     WHERE o.status <> 'CANCELLED'
       AND o.created_at >= (p_from::timestamp AT TIME ZONE 'Asia/Ho_Chi_Minh')
       AND o.created_at <  ((p_to + 1)::timestamp AT TIME ZONE 'Asia/Ho_Chi_Minh')
     GROUP BY oi.product_name_snapshot, oi.sku_snapshot
     ORDER BY 4 DESC, 3 DESC
     LIMIT greatest(least(coalesce(p_limit, 10), 100), 1);
$$;

-- p_threshold NULL = dùng ngưỡng riêng của từng biến thể (low_stock_threshold)
CREATE OR REPLACE FUNCTION fn_low_stock(p_threshold INT DEFAULT NULL)
RETURNS TABLE (sku TEXT, product_name TEXT, volume_ml INT, stock_qty INT, reserved_qty INT, threshold INT)
LANGUAGE sql STABLE AS $$
    SELECT v.sku::text, p.name::text, v.volume_ml, v.stock_qty, v.reserved_qty,
           coalesce(p_threshold, v.low_stock_threshold)
      FROM product_variants v JOIN products p ON p.id = v.product_id
     WHERE v.active AND v.stock_qty <= coalesce(p_threshold, v.low_stock_threshold)
     ORDER BY v.stock_qty, v.sku;
$$;

-- ---------------------------------------------------------------------
-- PROCEDURE thật (gọi bằng CALL): dọn giỏ hàng khách vãng lai bỏ quên.
-- Xóa theo lô và COMMIT sau mỗi lô để không giữ khóa lâu / không phình WAL.
-- Phải gọi ngoài transaction (autocommit), vì procedure tự COMMIT.
-- ---------------------------------------------------------------------
CREATE OR REPLACE PROCEDURE sp_cleanup_expired_carts(p_days INT DEFAULT 30, p_batch INT DEFAULT 500,
                                                     INOUT p_deleted INT DEFAULT 0)
LANGUAGE plpgsql AS $$
DECLARE n INT;
BEGIN
    p_deleted := 0;
    LOOP
        DELETE FROM carts WHERE id IN (
            SELECT id FROM carts
             WHERE user_id IS NULL AND updated_at < now() - make_interval(days => p_days)
             LIMIT p_batch);
        GET DIAGNOSTICS n = ROW_COUNT;
        p_deleted := p_deleted + n;
        COMMIT;
        EXIT WHEN n < p_batch;
    END LOOP;
END $$;

-- ---------------------------------------------------------------------
-- Trigger: tự cập nhật updated_at mỗi khi UPDATE (kể cả UPDATE viết tay trong SQL).
-- ---------------------------------------------------------------------
CREATE OR REPLACE FUNCTION set_updated_at()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    NEW.updated_at := now();
    RETURN NEW;
END $$;

DO $$
DECLARE t TEXT;
BEGIN
    FOR t IN SELECT c.table_name FROM information_schema.columns c
              JOIN information_schema.tables tb ON tb.table_schema = c.table_schema AND tb.table_name = c.table_name
             WHERE c.table_schema = current_schema() AND c.column_name = 'updated_at' AND tb.table_type = 'BASE TABLE'
    LOOP
        EXECUTE format('DROP TRIGGER IF EXISTS trg_%1$s_updated_at ON %1$I', t);
        EXECUTE format('CREATE TRIGGER trg_%1$s_updated_at BEFORE UPDATE ON %1$I FOR EACH ROW EXECUTE FUNCTION set_updated_at()', t);
    END LOOP;
END $$;
