-- 会话记忆表：按 memoryId 隔离，存序列化后的消息 JSON
CREATE TABLE IF NOT EXISTS chat_memory (
    memory_id      VARCHAR(64) PRIMARY KEY,
    messages_json  TEXT NOT NULL,
    updated_at     DATETIME NOT NULL,
    INDEX idx_updated_at (updated_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
