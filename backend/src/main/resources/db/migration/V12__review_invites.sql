-- Lịch gửi thư mời đánh giá: mỗi đơn đã giao tối đa một thư.
CREATE TABLE review_invites (
    order_code VARCHAR(20) PRIMARY KEY,
    due_at     TIMESTAMPTZ NOT NULL,
    status     VARCHAR(20) NOT NULL DEFAULT 'PENDING',  -- PENDING, SENT, SKIPPED (không có email / đã đánh giá)
    handled_at TIMESTAMPTZ
);
CREATE INDEX idx_review_invites_due ON review_invites(due_at) WHERE status = 'PENDING';
