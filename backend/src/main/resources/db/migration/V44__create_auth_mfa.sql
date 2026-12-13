-- 两步验证（TOTP）：每个用户一行，未确认的 setup 也算 pending。
CREATE TABLE IF NOT EXISTS auth_mfa (
    user_id        VARCHAR(64) PRIMARY KEY,
    secret         VARCHAR(64) NOT NULL,
    enabled        BOOLEAN     NOT NULL DEFAULT FALSE,
    recovery_codes TEXT,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    confirmed_at   TIMESTAMPTZ
);
