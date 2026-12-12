-- ===== Thanh toán online =====
-- payment_method: COD | MOMO | ZALOPAY | BANK_TRANSFER | CARD
-- payment_provider: cổng thực sự xử lý lần thanh toán gần nhất (momo, zalopay, vnpay, payos, bank)
-- payment_ref: mã giao dịch phía shop gửi cổng ở lần gần nhất (để tra cứu trạng thái khi IPN không tới)
ALTER TABLE orders ADD COLUMN payment_provider VARCHAR(20);
ALTER TABLE orders ADD COLUMN payment_ref VARCHAR(64);
CREATE INDEX idx_orders_pending_payment ON orders(created_at) WHERE status = 'PENDING_PAYMENT';

-- ===== Đánh giá của khách vãng lai đã nhận hàng (xác thực bằng mã đơn + SĐT) =====
ALTER TABLE reviews ALTER COLUMN user_id DROP NOT NULL;
ALTER TABLE reviews ADD COLUMN author_name VARCHAR(120);
-- Khách có tài khoản: 1 đánh giá / sản phẩm (UNIQUE cũ). Khách vãng lai: 1 đánh giá / sản phẩm / đơn.
CREATE UNIQUE INDEX uq_reviews_guest_order_product ON reviews(product_id, order_id) WHERE user_id IS NULL;
ALTER TABLE reviews ADD CONSTRAINT ck_reviews_author CHECK (user_id IS NOT NULL OR author_name IS NOT NULL);
