-- ===== Extensions & helpers =====
CREATE EXTENSION IF NOT EXISTS unaccent;
CREATE EXTENSION IF NOT EXISTS pg_trgm;

-- unaccent() không IMMUTABLE nên không dùng được trong index/generated column; bọc lại.
CREATE OR REPLACE FUNCTION f_unaccent(text) RETURNS text
    LANGUAGE sql IMMUTABLE PARALLEL SAFE STRICT AS
$$ SELECT public.unaccent('public.unaccent'::regdictionary, $1) $$;

-- ===== Catalog =====
CREATE TABLE brands (
    id          BIGSERIAL PRIMARY KEY,
    name        VARCHAR(120) NOT NULL,
    slug        VARCHAR(140) NOT NULL UNIQUE,
    country     VARCHAR(80),
    logo_url    VARCHAR(500),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE categories (
    id          BIGSERIAL PRIMARY KEY,
    parent_id   BIGINT REFERENCES categories(id),
    name        VARCHAR(120) NOT NULL,
    slug        VARCHAR(140) NOT NULL UNIQUE
);

CREATE TABLE products (
    id               BIGSERIAL PRIMARY KEY,
    brand_id         BIGINT NOT NULL REFERENCES brands(id),
    category_id      BIGINT REFERENCES categories(id),
    name             VARCHAR(200) NOT NULL,
    slug             VARCHAR(220) NOT NULL UNIQUE,
    concentration    VARCHAR(20)  NOT NULL,   -- PARFUM, EDP, EDT, EDC
    gender           VARCHAR(20)  NOT NULL,   -- MALE, FEMALE, UNISEX
    launch_year      INT,
    perfumer         VARCHAR(160),
    description      TEXT,
    status           VARCHAR(20)  NOT NULL DEFAULT 'DRAFT', -- DRAFT, PUBLISHED, ARCHIVED
    seo_title        VARCHAR(70),
    seo_description  VARCHAR(170),
    search_vector    TSVECTOR GENERATED ALWAYS AS (
        setweight(to_tsvector('simple', f_unaccent(lower(coalesce(name, '')))), 'A') ||
        setweight(to_tsvector('simple', f_unaccent(lower(coalesce(perfumer, '')))), 'C') ||
        setweight(to_tsvector('simple', f_unaccent(lower(coalesce(description, '')))), 'D')
    ) STORED,
    version          BIGINT NOT NULL DEFAULT 0,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_products_brand_status ON products(brand_id, status);
CREATE INDEX idx_products_search ON products USING GIN (search_vector);
CREATE INDEX idx_products_name_trgm ON products USING GIN (f_unaccent(lower(name)) gin_trgm_ops);

CREATE TABLE product_variants (
    id                   BIGSERIAL PRIMARY KEY,
    product_id           BIGINT NOT NULL REFERENCES products(id) ON DELETE CASCADE,
    sku                  VARCHAR(60) NOT NULL UNIQUE,
    volume_ml            INT NOT NULL CHECK (volume_ml > 0),
    type                 VARCHAR(10) NOT NULL,   -- FULL, DECANT, TESTER
    price                BIGINT NOT NULL CHECK (price >= 0),        -- VND
    compare_at_price     BIGINT CHECK (compare_at_price >= 0),
    cost_price           BIGINT NOT NULL DEFAULT 0 CHECK (cost_price >= 0),
    stock_qty            INT NOT NULL DEFAULT 0 CHECK (stock_qty >= 0),
    reserved_qty         INT NOT NULL DEFAULT 0 CHECK (reserved_qty >= 0),
    low_stock_threshold  INT NOT NULL DEFAULT 3,
    active               BOOLEAN NOT NULL DEFAULT TRUE,
    version              BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT chk_reserved_le_stock CHECK (reserved_qty <= stock_qty)
);
CREATE INDEX idx_variants_product ON product_variants(product_id);

CREATE TABLE fragrance_notes (
    id    BIGSERIAL PRIMARY KEY,
    name  VARCHAR(80) NOT NULL,
    slug  VARCHAR(100) NOT NULL UNIQUE
);

CREATE TABLE product_notes (
    product_id BIGINT NOT NULL REFERENCES products(id) ON DELETE CASCADE,
    note_id    BIGINT NOT NULL REFERENCES fragrance_notes(id),
    layer      VARCHAR(10) NOT NULL, -- TOP, MIDDLE, BASE
    PRIMARY KEY (product_id, note_id, layer)
);
CREATE INDEX idx_product_notes_note ON product_notes(note_id);

CREATE TABLE product_images (
    id          BIGSERIAL PRIMARY KEY,
    product_id  BIGINT NOT NULL REFERENCES products(id) ON DELETE CASCADE,
    variant_id  BIGINT REFERENCES product_variants(id) ON DELETE SET NULL,
    url         VARCHAR(500) NOT NULL,
    alt_text    VARCHAR(200) NOT NULL,
    sort_order  INT NOT NULL DEFAULT 0,
    width       INT,
    height      INT
);
CREATE INDEX idx_product_images_product ON product_images(product_id, sort_order);

CREATE TABLE slug_redirects (
    old_slug    VARCHAR(220) PRIMARY KEY,
    new_slug    VARCHAR(220) NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ===== Inventory =====
CREATE TABLE inventory_movements (
    id          BIGSERIAL PRIMARY KEY,
    variant_id  BIGINT NOT NULL REFERENCES product_variants(id),
    qty_change  INT NOT NULL,
    reason      VARCHAR(20) NOT NULL, -- IMPORT, SALE, RETURN, ADJUST
    unit_cost   BIGINT,
    ref_id      VARCHAR(60),
    note        VARCHAR(300),
    created_by  VARCHAR(120),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_inv_mov_variant ON inventory_movements(variant_id, created_at);

-- ===== Customer / Auth =====
CREATE TABLE users (
    id             BIGSERIAL PRIMARY KEY,
    email          VARCHAR(160) NOT NULL UNIQUE,
    password_hash  VARCHAR(100) NOT NULL,
    full_name      VARCHAR(120) NOT NULL,
    phone          VARCHAR(20),
    role           VARCHAR(20) NOT NULL DEFAULT 'CUSTOMER', -- ADMIN, STAFF, CUSTOMER
    marketing_consent BOOLEAN NOT NULL DEFAULT FALSE,
    enabled        BOOLEAN NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE refresh_tokens (
    id          BIGSERIAL PRIMARY KEY,
    user_id     BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash  VARCHAR(64) NOT NULL UNIQUE,  -- SHA-256 hex, không lưu token gốc
    expires_at  TIMESTAMPTZ NOT NULL,
    revoked_at  TIMESTAMPTZ,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE addresses (
    id          BIGSERIAL PRIMARY KEY,
    user_id     BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    recipient   VARCHAR(120) NOT NULL,
    phone       VARCHAR(20) NOT NULL,
    line1       VARCHAR(255) NOT NULL,
    ward        VARCHAR(120),
    district    VARCHAR(120),
    province    VARCHAR(120) NOT NULL,
    is_default  BOOLEAN NOT NULL DEFAULT FALSE
);

-- ===== Cart (lưu DB, khóa bằng token ngẫu nhiên phía client) =====
CREATE TABLE carts (
    id          UUID PRIMARY KEY,
    user_id     BIGINT REFERENCES users(id) ON DELETE SET NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE cart_items (
    id          BIGSERIAL PRIMARY KEY,
    cart_id     UUID NOT NULL REFERENCES carts(id) ON DELETE CASCADE,
    variant_id  BIGINT NOT NULL REFERENCES product_variants(id),
    qty         INT NOT NULL CHECK (qty > 0),
    UNIQUE (cart_id, variant_id)
);

-- ===== Orders =====
CREATE TABLE orders (
    id               BIGSERIAL PRIMARY KEY,
    code             VARCHAR(20) NOT NULL UNIQUE,
    user_id          BIGINT REFERENCES users(id),
    status           VARCHAR(20) NOT NULL,  -- PENDING_PAYMENT, CONFIRMED, SHIPPING, DELIVERED, CANCELLED
    subtotal         BIGINT NOT NULL,
    discount         BIGINT NOT NULL DEFAULT 0,
    shipping_fee     BIGINT NOT NULL DEFAULT 0,
    total            BIGINT NOT NULL,
    payment_method   VARCHAR(20) NOT NULL, -- COD (giai đoạn 1)
    payment_status   VARCHAR(20) NOT NULL, -- UNPAID, PAID, REFUNDED
    idempotency_key  VARCHAR(80) NOT NULL UNIQUE,
    request_hash     VARCHAR(64) NOT NULL,
    customer_name    VARCHAR(120) NOT NULL,
    customer_phone   VARCHAR(20) NOT NULL,
    customer_email   VARCHAR(160),
    shipping_address JSONB NOT NULL,
    note             VARCHAR(500),
    cancel_reason    VARCHAR(300),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    paid_at          TIMESTAMPTZ,
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_orders_status_created ON orders(status, created_at);
CREATE INDEX idx_orders_user ON orders(user_id, created_at);

CREATE TABLE order_items (
    id                     BIGSERIAL PRIMARY KEY,
    order_id               BIGINT NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    variant_id             BIGINT NOT NULL REFERENCES product_variants(id),
    sku_snapshot           VARCHAR(60) NOT NULL,
    product_name_snapshot  VARCHAR(260) NOT NULL,
    unit_price             BIGINT NOT NULL,
    cost_price_snapshot    BIGINT NOT NULL,
    qty                    INT NOT NULL CHECK (qty > 0)
);
CREATE INDEX idx_order_items_variant ON order_items(variant_id);
CREATE INDEX idx_order_items_order ON order_items(order_id);

CREATE TABLE order_status_history (
    id          BIGSERIAL PRIMARY KEY,
    order_id    BIGINT NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
    from_status VARCHAR(20),
    to_status   VARCHAR(20) NOT NULL,
    changed_by  VARCHAR(120),
    note        VARCHAR(300),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ===== Audit =====
CREATE TABLE audit_log (
    id          BIGSERIAL PRIMARY KEY,
    actor       VARCHAR(120),
    action      VARCHAR(60) NOT NULL,
    entity      VARCHAR(60) NOT NULL,
    entity_id   VARCHAR(60),
    detail      JSONB,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
