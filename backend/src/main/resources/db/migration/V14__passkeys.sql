-- Đăng nhập bằng Passkey (WebAuthn). Tên bảng/cột của user_entities và user_credentials do Spring Security quy định
-- (JdbcPublicKeyCredentialUserEntityRepository, JdbcUserCredentialRepository), không đổi được.
-- Chỉ lưu khóa công khai: vân tay, khuôn mặt và khóa riêng không bao giờ rời thiết bị của khách.
CREATE TABLE user_entities (
    id           VARCHAR(100) PRIMARY KEY,            -- mã ngẫu nhiên gửi cho thiết bị, không lộ users.id
    name         VARCHAR(160) NOT NULL UNIQUE REFERENCES users(email) ON UPDATE CASCADE ON DELETE CASCADE,
    display_name VARCHAR(200) NOT NULL
);

CREATE TABLE user_credentials (
    credential_id                VARCHAR(1400) PRIMARY KEY,   -- base64url, chuẩn cho phép tối đa 1023 byte
    user_entity_user_id          VARCHAR(100) NOT NULL REFERENCES user_entities(id) ON DELETE CASCADE,
    public_key                   BYTEA        NOT NULL,
    signature_count              BIGINT       NOT NULL,
    uv_initialized               BOOLEAN      NOT NULL,
    backup_eligible              BOOLEAN      NOT NULL,
    authenticator_transports     VARCHAR(200) NOT NULL,
    public_key_credential_type   VARCHAR(50)  NOT NULL,
    backup_state                 BOOLEAN      NOT NULL,
    attestation_object           BYTEA,
    attestation_client_data_json BYTEA,
    created                      TIMESTAMPTZ  NOT NULL,
    last_used                    TIMESTAMPTZ  NOT NULL,
    label                        VARCHAR(60)  NOT NULL
);
CREATE INDEX idx_user_credentials_user ON user_credentials(user_entity_user_id);

-- API không có session nên challenge nằm ở đây: dùng một lần, hết hạn sau 5 phút.
CREATE TABLE passkey_challenges (
    challenge  VARCHAR(64) PRIMARY KEY,
    user_id    BIGINT REFERENCES users(id) ON DELETE CASCADE,  -- NULL = đăng nhập, có giá trị = thêm Passkey cho người đó
    expires_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX idx_passkey_challenges_expires ON passkey_challenges(expires_at);
