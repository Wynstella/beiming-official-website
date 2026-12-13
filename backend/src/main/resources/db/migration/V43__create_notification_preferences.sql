-- 通知偏好：按用户 × 类型保存站内消息开关。
CREATE TABLE IF NOT EXISTS notification_preferences (
    user_id           VARCHAR(64)  NOT NULL,
    notification_type VARCHAR(32)  NOT NULL,
    in_app            BOOLEAN      NOT NULL DEFAULT TRUE,
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, notification_type)
);
