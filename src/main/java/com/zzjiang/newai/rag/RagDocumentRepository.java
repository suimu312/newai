package com.zzjiang.newai.rag;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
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
 * RAG 文档表访问：所有读写都带 user_id，保证个人知识库隔离；启动时兼容旧表结构自动补列。
 */
@Slf4j
@Repository
public class RagDocumentRepository {

    private static final RowMapper<RagDocument> ROW_MAPPER = (rs, rowNum) -> new RagDocument(
            rs.getLong("id"),
            rs.getLong("user_id"),
            rs.getString("title"),
            rs.getString("source"),
            rs.getString("content"),
            rs.getString("content_hash"),
            rs.getInt("version"),
            rs.getTimestamp("created_at").toLocalDateTime()
    );

    private final JdbcTemplate jdbcTemplate;

    public RagDocumentRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 兼容旧版本已经创建过的 rag_document 表，自动补齐 user_id / content_hash / version 列。
     */
    @PostConstruct
    public void migrateLegacyTable() {
        try {
            addColumnIfMissing("user_id", "BIGINT NOT NULL DEFAULT 0");
            addColumnIfMissing("content_hash", "VARCHAR(64) NOT NULL DEFAULT ''");
            addColumnIfMissing("version", "INT NOT NULL DEFAULT 1");
        } catch (Exception e) {
            log.warn("检查 rag_document 旧表结构失败（若为首次启动可忽略）: {}", e.getMessage());
        }
    }

    private void addColumnIfMissing(String column, String definition) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() " +
                "AND table_name = 'rag_document' AND column_name = ?",
                Integer.class, column);
        if (count != null && count > 0) {
            return;
        }
        jdbcTemplate.execute("ALTER TABLE rag_document ADD COLUMN " + column + " " + definition);
        log.info("rag_document 已补充列 {}", column);
    }

    public List<RagDocument> findByUserId(long userId) {
        return jdbcTemplate.query(
                "SELECT id, user_id, title, source, content, content_hash, version, created_at " +
                "FROM rag_document WHERE user_id = ? ORDER BY id ASC",
                ROW_MAPPER, userId);
    }

    public Optional<RagDocument> findByIdAndUserId(long id, long userId) {
        return jdbcTemplate.query(
                "SELECT id, user_id, title, source, content, content_hash, version, created_at " +
                "FROM rag_document WHERE id = ? AND user_id = ?",
                ROW_MAPPER, id, userId).stream().findFirst();
    }

    public Optional<RagDocument> findByUserIdAndHash(long userId, String contentHash) {
        return jdbcTemplate.query(
                "SELECT id, user_id, title, source, content, content_hash, version, created_at " +
                "FROM rag_document WHERE user_id = ? AND content_hash = ?",
                ROW_MAPPER, userId, contentHash).stream().findFirst();
    }

    public long countByUserId(long userId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM rag_document WHERE user_id = ?", Long.class, userId);
        return count == null ? 0 : count;
    }

    public List<Long> findDistinctUserIds() {
        return jdbcTemplate.queryForList(
                "SELECT DISTINCT user_id FROM rag_document WHERE user_id > 0", Long.class);
    }

    public RagDocument save(long userId, String title, String source, String content, String contentHash) {
        LocalDateTime now = LocalDateTime.now();
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO rag_document (user_id, title, source, content, content_hash, version, created_at) " +
                    "VALUES (?, ?, ?, ?, ?, 1, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, userId);
            ps.setString(2, title);
            ps.setString(3, source);
            ps.setString(4, content);
            ps.setString(5, contentHash);
            ps.setTimestamp(6, Timestamp.valueOf(now));
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key == null) {
            throw new IllegalStateException("保存 RAG 文档后未获取到主键");
        }
        return new RagDocument(key.longValue(), userId, title, source, content, contentHash, 1, now);
    }

    public boolean deleteByIdAndUserId(long id, long userId) {
        return jdbcTemplate.update(
                "DELETE FROM rag_document WHERE id = ? AND user_id = ?", id, userId) > 0;
    }
}
