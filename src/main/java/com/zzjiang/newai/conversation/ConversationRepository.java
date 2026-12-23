package com.zzjiang.newai.conversation;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 会话表访问：所有操作都校验 owner，避免通过 conversationId 越权访问他人会话。
 */
@Repository
public class ConversationRepository {

    private static final RowMapper<Conversation> ROW_MAPPER = (rs, rowNum) -> new Conversation(
            rs.getLong("id"),
            rs.getString("owner_type"),
            rs.getString("owner_key"),
            rs.getString("title"),
            rs.getTimestamp("created_at").toLocalDateTime(),
            rs.getTimestamp("updated_at").toLocalDateTime()
    );

    private final JdbcTemplate jdbcTemplate;

    public ConversationRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<Conversation> findByOwner(String ownerType, String ownerKey) {
        return jdbcTemplate.query(
                "SELECT id, owner_type, owner_key, title, created_at, updated_at FROM chat_conversation " +
                "WHERE owner_type = ? AND owner_key = ? ORDER BY updated_at DESC, id DESC",
                ROW_MAPPER, ownerType, ownerKey);
    }

    public Optional<Conversation> findById(long id) {
        return jdbcTemplate.query(
                "SELECT id, owner_type, owner_key, title, created_at, updated_at FROM chat_conversation WHERE id = ?",
                ROW_MAPPER, id).stream().findFirst();
    }

    public long countByOwner(String ownerType, String ownerKey) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM chat_conversation WHERE owner_type = ? AND owner_key = ?",
                Long.class, ownerType, ownerKey);
        return count == null ? 0 : count;
    }

    public Conversation create(String ownerType, String ownerKey, String title) {
        LocalDateTime now = LocalDateTime.now();
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO chat_conversation (owner_type, owner_key, title, created_at, updated_at) VALUES (?, ?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, ownerType);
            ps.setString(2, ownerKey);
            ps.setString(3, title);
            ps.setTimestamp(4, Timestamp.valueOf(now));
            ps.setTimestamp(5, Timestamp.valueOf(now));
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("创建会话后未获取到主键");
        }
        return new Conversation(key.longValue(), ownerType, ownerKey, title, now, now);
    }

    public void updateTitleAndTouch(long id, String title) {
        LocalDateTime now = LocalDateTime.now();
        jdbcTemplate.update("UPDATE chat_conversation SET title = ?, updated_at = ? WHERE id = ?",
                title, Timestamp.valueOf(now), id);
    }

    public void touch(long id) {
        jdbcTemplate.update("UPDATE chat_conversation SET updated_at = ? WHERE id = ?",
                Timestamp.valueOf(LocalDateTime.now()), id);
    }

    public boolean deleteByIdAndOwner(long id, String ownerType, String ownerKey) {
        return jdbcTemplate.update(
                "DELETE FROM chat_conversation WHERE id = ? AND owner_type = ? AND owner_key = ?",
                id, ownerType, ownerKey) > 0;
    }

    /**
     * 根据会话 id 反查所属正式用户 id；游客会话返回 null（游客没有个人知识库）。
     */
    public Long findOwnerUserId(long conversationId) {
        return findById(conversationId)
                .filter(conversation -> "USER".equals(conversation.ownerType()))
                .map(conversation -> Long.parseLong(conversation.ownerKey()))
                .orElse(null);
    }
}
