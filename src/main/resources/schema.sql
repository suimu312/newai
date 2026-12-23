-- 会话记忆表：按 memoryId 隔离，存序列化后的消息 JSON
CREATE TABLE IF NOT EXISTS chat_memory (
    memory_id      VARCHAR(64) PRIMARY KEY,
    messages_json  TEXT NOT NULL,
    updated_at     DATETIME NOT NULL,
    INDEX idx_updated_at (updated_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 用户表：工作台账号，密码使用 BCrypt 存储
CREATE TABLE IF NOT EXISTS app_user (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    username       VARCHAR(50) NOT NULL,
    password_hash  VARCHAR(200) NOT NULL,
    display_name   VARCHAR(80) NOT NULL,
    created_at     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY uk_app_user_username (username)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 工作台任务表：按 user_id 隔离，id 由客户端生成（UUID），支持离线创建后同步
CREATE TABLE IF NOT EXISTS work_task (
    user_id        BIGINT NOT NULL,
    id             VARCHAR(64) NOT NULL,
    title          VARCHAR(120) NOT NULL,
    note           VARCHAR(500) NOT NULL DEFAULT '',
    tag            VARCHAR(40) NOT NULL DEFAULT '',
    status         VARCHAR(16) NOT NULL,
    priority       VARCHAR(16) NOT NULL,
    sort_order     INT NOT NULL DEFAULT 0,
    created_at     DATETIME NOT NULL,
    updated_at     DATETIME NOT NULL,
    completed_at   DATETIME NULL,
    PRIMARY KEY (user_id, id),
    INDEX idx_work_task_order (user_id, sort_order),
    CONSTRAINT fk_work_task_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- RAG 知识库文档表：按 user_id 隔离，content_hash 用于同用户文档去重
CREATE TABLE IF NOT EXISTS rag_document (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id        BIGINT NOT NULL,
    title          VARCHAR(200) NOT NULL,
    source         VARCHAR(200) NOT NULL DEFAULT 'upload',
    content        TEXT NOT NULL,
    content_hash   VARCHAR(64) NOT NULL DEFAULT '',
    version        INT NOT NULL DEFAULT 1,
    created_at     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_rag_doc_user (user_id, created_at),
    INDEX idx_rag_doc_hash (user_id, content_hash)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 多会话表：登录用户与游客各自拥有独立会话，会话 id 同时作为 LangChain4j 的 memoryId
CREATE TABLE IF NOT EXISTS chat_conversation (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_type     VARCHAR(8) NOT NULL,
    owner_key      VARCHAR(64) NOT NULL,
    title          VARCHAR(120) NOT NULL,
    created_at     DATETIME NOT NULL,
    updated_at     DATETIME NOT NULL,
    INDEX idx_chat_conv_owner (owner_type, owner_key, updated_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 任务同步版本号：用于多端同步乐观锁，防止旧版本覆盖新数据
CREATE TABLE IF NOT EXISTS work_task_meta (
    user_id        BIGINT PRIMARY KEY,
    version        BIGINT NOT NULL DEFAULT 0,
    updated_at     DATETIME NOT NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- Agent 写操作确认单：AI 先提交草案，用户确认后才真正写任务；idempotency_key 保证重复调用幂等
CREATE TABLE IF NOT EXISTS agent_action (
    id               VARCHAR(36) PRIMARY KEY,
    user_id          BIGINT NOT NULL,
    conversation_id  BIGINT NULL,
    action_type      VARCHAR(16) NOT NULL,
    payload_json     TEXT NOT NULL,
    idempotency_key  VARCHAR(128) NOT NULL,
    status           VARCHAR(16) NOT NULL,
    result_task_id   VARCHAR(64) NULL,
    created_at       DATETIME NOT NULL,
    resolved_at      DATETIME NULL,
    UNIQUE KEY uk_agent_action_idem (user_id, idempotency_key),
    INDEX idx_agent_action_user (user_id, status, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- Agent 工具调用审计日志
CREATE TABLE IF NOT EXISTS agent_tool_log (
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id          BIGINT NOT NULL,
    conversation_id  BIGINT NULL,
    tool_name        VARCHAR(64) NOT NULL,
    args_summary     VARCHAR(500) NOT NULL DEFAULT '',
    success          TINYINT NOT NULL DEFAULT 1,
    error_message    VARCHAR(300) NULL,
    duration_ms      INT NOT NULL DEFAULT 0,
    created_at       DATETIME NOT NULL,
    INDEX idx_agent_log_user (user_id, created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;

-- 用户级 AI 偏好持久化
CREATE TABLE IF NOT EXISTS user_preference (
    user_id          BIGINT PRIMARY KEY,
    response_language VARCHAR(16) NOT NULL DEFAULT 'zh-CN',
    style            VARCHAR(32) NOT NULL DEFAULT 'balanced',
    custom_prompt    VARCHAR(500) NOT NULL DEFAULT '',
    updated_at       DATETIME NOT NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
