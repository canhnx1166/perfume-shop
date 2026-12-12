-- Ảnh khách đính kèm trong đánh giá (kiểu Shopee): tải lên trước (review_id NULL), gắn vào đánh giá khi gửi.
-- Chỉ URL do chính server lưu mới gắn được (khách không chèn được ảnh ngoài).
CREATE TABLE review_images (
    id          BIGSERIAL PRIMARY KEY,
    review_id   BIGINT REFERENCES reviews(id) ON DELETE CASCADE,
    url         VARCHAR(500) NOT NULL UNIQUE,
    sort_order  SMALLINT NOT NULL DEFAULT 0,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_review_images_review ON review_images(review_id, sort_order);

-- Nút "Hữu ích" dưới đánh giá: mỗi tài khoản bấm 1 lần / đánh giá.
CREATE TABLE review_likes (
    review_id   BIGINT NOT NULL REFERENCES reviews(id) ON DELETE CASCADE,
    user_id     BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (review_id, user_id)
);
