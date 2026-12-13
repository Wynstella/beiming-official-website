CREATE TABLE IF NOT EXISTS dm_conversations (
    conversation_id VARCHAR(64) PRIMARY KEY,
    created_at TIMESTAMPTZ NOT NULL,
    last_message_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS dm_participants (
    conversation_id VARCHAR(64) NOT NULL REFERENCES dm_conversations (conversation_id) ON DELETE CASCADE,
    user_id VARCHAR(64) NOT NULL,
    joined_at TIMESTAMPTZ NOT NULL,
    last_read_at TIMESTAMPTZ,
    muted BOOLEAN NOT NULL DEFAULT FALSE,
    blocked BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (conversation_id, user_id)
);

CREATE TABLE IF NOT EXISTS dm_messages (
    message_id VARCHAR(64) PRIMARY KEY,
    conversation_id VARCHAR(64) NOT NULL REFERENCES dm_conversations (conversation_id) ON DELETE CASCADE,
    sender_id VARCHAR(64) NOT NULL,
    body TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    deleted_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_dm_messages_conversation ON dm_messages (conversation_id, created_at);
CREATE INDEX IF NOT EXISTS idx_dm_participants_user ON dm_participants (user_id);
