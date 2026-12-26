-- Bảng thống kê dựng từ sự kiện Kafka (consumer group perfume-sales-stats), KHÔNG phải nguồn dữ liệu gốc.
-- Mỗi đơn một dòng, mỗi sự kiện chỉ điền phần của nó: nhận trùng hoặc sai thứ tự vẫn ra cùng kết quả.
-- Có thể xóa sạch rồi dựng lại bằng cách cho consumer đọc lại topic từ đầu (trong hạn giữ bản tin 7 ngày).
CREATE TABLE order_event_stats (
    order_code   VARCHAR(40) PRIMARY KEY,
    placed_at    TIMESTAMPTZ,          -- giờ bản tin vào Kafka
    units        INT,
    total        BIGINT,
    paid_at      TIMESTAMPTZ,
    paid_amount  BIGINT,
    cancelled_at TIMESTAMPTZ
);
CREATE INDEX idx_order_event_stats_placed ON order_event_stats(placed_at);
