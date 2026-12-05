-- ===== Promotion: mã giảm giá =====
CREATE TABLE coupons (
    id               BIGSERIAL PRIMARY KEY,
    code             VARCHAR(40) NOT NULL UNIQUE,
    description      VARCHAR(200),
    type             VARCHAR(10) NOT NULL,            -- PERCENT, FIXED
    value            BIGINT NOT NULL CHECK (value > 0), -- % (1-100) hoặc VND
    min_subtotal     BIGINT NOT NULL DEFAULT 0,
    max_discount     BIGINT,                          -- trần giảm cho PERCENT
    starts_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    ends_at          TIMESTAMPTZ,
    usage_limit      INT,                             -- null = không giới hạn
    used_count       INT NOT NULL DEFAULT 0,
    once_per_customer BOOLEAN NOT NULL DEFAULT TRUE,  -- theo SĐT
    active           BOOLEAN NOT NULL DEFAULT TRUE,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_coupon_percent CHECK (type <> 'PERCENT' OR value <= 100),
    CONSTRAINT chk_coupon_usage CHECK (usage_limit IS NULL OR used_count <= usage_limit)
);

CREATE TABLE coupon_usages (
    id          BIGSERIAL PRIMARY KEY,
    coupon_id   BIGINT NOT NULL REFERENCES coupons(id),
    order_id    BIGINT NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    phone       VARCHAR(20) NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (order_id)
);
CREATE INDEX idx_coupon_usages_phone ON coupon_usages(coupon_id, phone);

ALTER TABLE orders ADD COLUMN coupon_code VARCHAR(40);

-- ===== Promotion: flash sale =====
CREATE TABLE flash_sales (
    id         BIGSERIAL PRIMARY KEY,
    name       VARCHAR(120) NOT NULL,
    starts_at  TIMESTAMPTZ NOT NULL,
    ends_at    TIMESTAMPTZ NOT NULL,
    active     BOOLEAN NOT NULL DEFAULT TRUE,
    CONSTRAINT chk_flash_time CHECK (ends_at > starts_at)
);

CREATE TABLE flash_sale_items (
    id             BIGSERIAL PRIMARY KEY,
    flash_sale_id  BIGINT NOT NULL REFERENCES flash_sales(id) ON DELETE CASCADE,
    variant_id     BIGINT NOT NULL REFERENCES product_variants(id),
    sale_price     BIGINT NOT NULL CHECK (sale_price >= 0),
    quota          INT NOT NULL CHECK (quota > 0),
    sold_qty       INT NOT NULL DEFAULT 0,
    UNIQUE (flash_sale_id, variant_id),
    CONSTRAINT chk_flash_quota CHECK (sold_qty >= 0 AND sold_qty <= quota)
);
CREATE INDEX idx_flash_items_variant ON flash_sale_items(variant_id);

ALTER TABLE order_items ADD COLUMN list_price BIGINT;            -- giá gốc lúc đặt (để hiển thị gạch ngang)
ALTER TABLE order_items ADD COLUMN flash_sale_item_id BIGINT REFERENCES flash_sale_items(id);

-- ===== Review (chỉ khách đã nhận hàng) =====
CREATE TABLE reviews (
    id          BIGSERIAL PRIMARY KEY,
    product_id  BIGINT NOT NULL REFERENCES products(id) ON DELETE CASCADE,
    user_id     BIGINT NOT NULL REFERENCES users(id),
    order_id    BIGINT NOT NULL REFERENCES orders(id),
    rating      SMALLINT NOT NULL CHECK (rating BETWEEN 1 AND 5),
    content     VARCHAR(2000),
    variant_label VARCHAR(80),
    approved    BOOLEAN NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (product_id, user_id)
);
CREATE INDEX idx_reviews_product ON reviews(product_id, created_at DESC);

-- ===== Wishlist =====
CREATE TABLE wishlists (
    user_id     BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    product_id  BIGINT NOT NULL REFERENCES products(id) ON DELETE CASCADE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, product_id)
);

-- ===== Banner trang chủ =====
CREATE TABLE banners (
    id          BIGSERIAL PRIMARY KEY,
    title       VARCHAR(120) NOT NULL,
    subtitle    VARCHAR(200),
    image_url   VARCHAR(500),
    link_url    VARCHAR(300),
    bg_color    VARCHAR(20),
    sort_order  INT NOT NULL DEFAULT 0,
    active      BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE INDEX idx_orders_created ON orders(created_at);

-- Flash sale đang hiệu lực, mỗi biến thể lấy giá thấp nhất nếu trùng nhiều chương trình.
CREATE VIEW active_flash_items AS
SELECT DISTINCT ON (fi.variant_id)
       fi.id, fi.variant_id, fi.sale_price, fi.quota, fi.sold_qty, fs.id AS flash_sale_id, fs.name, fs.ends_at
FROM flash_sale_items fi
JOIN flash_sales fs ON fs.id = fi.flash_sale_id
WHERE fs.active AND now() >= fs.starts_at AND now() < fs.ends_at AND fi.sold_qty < fi.quota
ORDER BY fi.variant_id, fi.sale_price;

-- Số đã bán (không tính đơn hủy) và điểm đánh giá theo sản phẩm.
CREATE VIEW product_stats AS
SELECT p.id AS product_id,
       coalesce((SELECT sum(oi.qty) FROM order_items oi JOIN orders o ON o.id = oi.order_id
                 JOIN product_variants v ON v.id = oi.variant_id
                 WHERE v.product_id = p.id AND o.status <> 'CANCELLED'), 0)::int AS sold_count,
       (SELECT round(avg(r.rating)::numeric, 1) FROM reviews r WHERE r.product_id = p.id AND r.approved)::float8 AS rating_avg,
       (SELECT count(*) FROM reviews r WHERE r.product_id = p.id AND r.approved)::int AS rating_count
FROM products p;
