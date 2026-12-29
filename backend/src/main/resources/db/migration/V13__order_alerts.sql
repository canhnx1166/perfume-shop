-- Cảnh báo đơn bất thường do risk-service gửi về qua Kafka. Chỉ để admin xem, không tự đổi trạng thái đơn.
CREATE TABLE order_alerts (
    order_code     VARCHAR(20) NOT NULL REFERENCES orders(code) ON DELETE CASCADE,
    rule           VARCHAR(40) NOT NULL,        -- COD_SAME_PHONE
    order_count    INT         NOT NULL,        -- số đơn cùng số điện thoại trong khoảng thời gian
    window_minutes INT         NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (order_code, rule)
);
