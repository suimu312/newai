package com.zzjiang.newai.memory;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ChatMessageDeserializer;
import dev.langchain4j.data.message.ChatMessageSerializer;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 基于 MySQL 的会话记忆存储。
 * 实现 LangChain4j 的 ChatMemoryStore 接口，按 memoryId 隔离会话，
 * 消息用 ChatMessageSerializer 序列化为 JSON 存入数据库，进程重启后仍可恢复。
 */
@Slf4j
@Repository
public class MySQLChatMemoryStore implements ChatMemoryStore {

    private final JdbcTemplate jdbcTemplate;

    public MySQLChatMemoryStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public List<ChatMessage> getMessages(Object memoryId) {
        String json = jdbcTemplate.query(
                "SELECT messages_json FROM chat_memory WHERE memory_id = ?",
                rs -> rs.next() ? rs.getString(1) : null,
                String.valueOf(memoryId));
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return ChatMessageDeserializer.messagesFromJson(json);
        } catch (Exception e) {
            log.warn("会话记忆反序列化失败，memoryId={}，将忽略该会话历史: {}", memoryId, e.getMessage());
            return List.of();
        }
    }

    @Override
    public void updateMessages(Object memoryId, List<ChatMessage> messages) {
        String json = ChatMessageSerializer.messagesToJson(messages);
        jdbcTemplate.update(
                "INSERT INTO chat_memory (memory_id, messages_json, updated_at) VALUES (?, ?, NOW()) " +
                "ON DUPLICATE KEY UPDATE messages_json = VALUES(messages_json), updated_at = NOW()",
                String.valueOf(memoryId), json);
    }

    @Override
    public void deleteMessages(Object memoryId) {
        jdbcTemplate.update("DELETE FROM chat_memory WHERE memory_id = ?", String.valueOf(memoryId));
    }
}
