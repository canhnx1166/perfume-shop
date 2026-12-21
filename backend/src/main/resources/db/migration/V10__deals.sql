-- ===== Promotion: mua kèm deal sốc (ADD_ON) và combo (COMBO) =====
-- ADD_ON: mua sản phẩm chính (MAIN) thì được mua sản phẩm kèm (ADD_ON) với deal_price,
--         tối đa max_per_main suất giá sốc cho mỗi sản phẩm chính trong đơn.
-- COMBO:  mua từ min_qty sản phẩm bất kỳ trong nhóm thì cả nhóm giảm percent %.
CREATE TABLE deals (
    id            BIGSERIAL PRIMARY KEY,
    name          VARCHAR(120) NOT NULL,
    type          VARCHAR(10) NOT NULL,
    min_qty       INT,
    percent       INT,
    max_per_main  INT,
    starts_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    ends_at       TIMESTAMPTZ,
    active        BOOLEAN NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_deal_type CHECK (
        (type = 'ADD_ON' AND max_per_main >= 1 AND min_qty IS NULL AND percent IS NULL)
        OR (type = 'COMBO' AND min_qty >= 2 AND percent BETWEEN 1 AND 90 AND max_per_main IS NULL)),
    CONSTRAINT chk_deal_time CHECK (ends_at IS NULL OR ends_at > starts_at)
);

CREATE TABLE deal_items (
    id          BIGSERIAL PRIMARY KEY,
    deal_id     BIGINT NOT NULL REFERENCES deals(id) ON DELETE CASCADE,
    variant_id  BIGINT NOT NULL REFERENCES product_variants(id) ON DELETE CASCADE,
    role        VARCHAR(10) NOT NULL,            -- MAIN, ADD_ON, COMBO
    deal_price  BIGINT CHECK (deal_price >= 0),  -- chỉ có với ADD_ON
    UNIQUE (deal_id, variant_id),
    CONSTRAINT chk_deal_item_role CHECK (role IN ('MAIN', 'ADD_ON', 'COMBO')),
    CONSTRAINT chk_deal_item_price CHECK ((role = 'ADD_ON') = (deal_price IS NOT NULL))
);
CREATE INDEX idx_deal_items_variant ON deal_items(variant_id);

CREATE VIEW active_deals AS
SELECT * FROM deals WHERE active AND now() >= starts_at AND (ends_at IS NULL OR now() < ends_at);

-- Dòng đơn mua với giá deal (một SKU có thể tách 2 dòng: phần giá deal và phần giá thường)
ALTER TABLE order_items ADD COLUMN deal_id BIGINT REFERENCES deals(id);
