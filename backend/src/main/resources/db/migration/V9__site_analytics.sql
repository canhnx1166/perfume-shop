-- Theo dõi truy cập đơn giản cho trang Tổng quan (không lưu IP, không cookie bên thứ ba).
-- visitor_id: UUID ngẫu nhiên trình duyệt tự tạo, lưu localStorage.
CREATE TABLE site_events (
    id            BIGSERIAL PRIMARY KEY,
    visitor_id    VARCHAR(40)  NOT NULL,
    type          VARCHAR(20)  NOT NULL,  -- SESSION_START, PAGE_VIEW, PRODUCT_VIEW, ADD_TO_CART, BEGIN_CHECKOUT
    path          VARCHAR(300),
    product_slug  VARCHAR(220),
    source        VARCHAR(20),            -- chỉ có ở SESSION_START: DIRECT, SEARCH, SOCIAL, REFERRAL, EMAIL, ADS
    referrer_host VARCHAR(120),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_site_events_type_created ON site_events(type, created_at);
CREATE INDEX idx_site_events_created ON site_events(created_at);

-- Mục tiêu doanh thu theo tháng (month = ngày 1 của tháng).
CREATE TABLE sales_targets (
    month       DATE PRIMARY KEY CHECK (extract(day FROM month) = 1),
    amount      BIGINT NOT NULL CHECK (amount > 0),
    updated_by  VARCHAR(160),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
