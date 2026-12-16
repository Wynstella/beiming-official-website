CREATE TABLE IF NOT EXISTS follows (
    follow_id VARCHAR(64) PRIMARY KEY,
    follower_user_id VARCHAR(64) NOT NULL,
    follower_member_id VARCHAR(64),
    followee_user_id VARCHAR(64) NOT NULL,
    followee_member_id VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_follows_follower_followee UNIQUE (follower_user_id, followee_user_id)
);

CREATE INDEX IF NOT EXISTS idx_follows_follower ON follows (follower_user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_follows_followee ON follows (followee_member_id, created_at DESC);
