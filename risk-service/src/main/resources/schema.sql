-- Không lưu số điện thoại, chỉ lưu mã băm để so khớp. Tự xóa sau 1 ngày.
CREATE TABLE IF NOT EXISTS cod_orders (
    order_code VARCHAR(20) PRIMARY KEY,
    phone_hash CHAR(64) NOT NULL,
    placed_at  TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_cod_orders_phone ON cod_orders(phone_hash, placed_at);
