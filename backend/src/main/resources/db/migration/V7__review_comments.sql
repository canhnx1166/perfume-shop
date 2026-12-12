-- Bình luận / trả lời dưới mỗi đánh giá: khách có tài khoản hỏi thêm, shop (ADMIN/STAFF) phản hồi.
CREATE TABLE review_comments (
    id          BIGSERIAL PRIMARY KEY,
    review_id   BIGINT NOT NULL REFERENCES reviews(id) ON DELETE CASCADE,
    user_id     BIGINT NOT NULL REFERENCES users(id),
    from_shop   BOOLEAN NOT NULL DEFAULT FALSE,
    content     VARCHAR(1000) NOT NULL CHECK (length(btrim(content)) > 0),
    approved    BOOLEAN NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_review_comments_review ON review_comments(review_id, created_at);
