-- ShedLock: khóa phân tán cho các job @Scheduled, để khi chạy nhiều instance backend thì mỗi job chỉ chạy ở 1 nơi.
CREATE TABLE IF NOT EXISTS shedlock (
    name       VARCHAR(64)  NOT NULL PRIMARY KEY,
    lock_until TIMESTAMPTZ  NOT NULL,
    locked_at  TIMESTAMPTZ  NOT NULL,
    locked_by  VARCHAR(255) NOT NULL
);
