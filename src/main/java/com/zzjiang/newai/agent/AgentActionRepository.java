package com.zzjiang.newai.agent;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public class AgentActionRepository {

    private static final RowMapper<AgentAction> ROW_MAPPER = (rs, rowNum) -> new AgentAction(
            rs.getString("id"),
            rs.getLong("user_id"),
            rs.getObject("conversation_id") == null ? null : rs.getLong("conversation_id"),
            rs.getString("action_type"),
            rs.getString("payload_json"),
            rs.getString("idempotency_key"),
            rs.getString("status"),
            rs.getString("result_task_id"),
            rs.getTimestamp("created_at").toLocalDateTime(),
            rs.getTimestamp("resolved_at") == null ? null : rs.getTimestamp("resolved_at").toLocalDateTime()
    );

    private final JdbcTemplate jdbcTemplate;

    public AgentActionRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void insert(AgentAction action) {
        jdbcTemplate.update(
                "INSERT INTO agent_action (id, user_id, conversation_id, action_type, payload_json, idempotency_key, " +
                "status, result_task_id, created_at, resolved_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                action.id(), action.userId(), action.conversationId(), action.actionType(), action.payloadJson(),
                action.idempotencyKey(), action.status(), action.resultTaskId(),
                Timestamp.valueOf(action.createdAt()),
                action.resolvedAt() == null ? null : Timestamp.valueOf(action.resolvedAt()));
    }

    public Optional<AgentAction> findByIdAndUser(String id, long userId) {
        return jdbcTemplate.query(
                "SELECT id, user_id, conversation_id, action_type, payload_json, idempotency_key, status, " +
                "result_task_id, created_at, resolved_at FROM agent_action WHERE id = ? AND user_id = ?",
                ROW_MAPPER, id, userId).stream().findFirst();
    }

    public Optional<AgentAction> lockByIdAndUser(String id, long userId) {
        return jdbcTemplate.query(
                "SELECT id, user_id, conversation_id, action_type, payload_json, idempotency_key, status, " +
                "result_task_id, created_at, resolved_at FROM agent_action WHERE id = ? AND user_id = ? FOR UPDATE",
                ROW_MAPPER, id, userId).stream().findFirst();
    }

    public Optional<AgentAction> findByIdempotencyKey(long userId, String key) {
        return jdbcTemplate.query(
                "SELECT id, user_id, conversation_id, action_type, payload_json, idempotency_key, status, " +
                "result_task_id, created_at, resolved_at FROM agent_action WHERE user_id = ? AND idempotency_key = ?",
                ROW_MAPPER, userId, key).stream().findFirst();
    }

    public void updateStatus(String id, long userId, String status, String resultTaskId, LocalDateTime resolvedAt) {
        jdbcTemplate.update(
                "UPDATE agent_action SET status = ?, result_task_id = ?, resolved_at = ? WHERE id = ? AND user_id = ?",
                status, resultTaskId, resolvedAt == null ? null : Timestamp.valueOf(resolvedAt), id, userId);
    }

    public List<AgentAction> findByUser(long userId, String status) {
        if (status == null || status.isBlank()) {
            return jdbcTemplate.query(
                    "SELECT id, user_id, conversation_id, action_type, payload_json, idempotency_key, status, " +
                    "result_task_id, created_at, resolved_at FROM agent_action WHERE user_id = ? " +
                    "ORDER BY created_at DESC LIMIT 50", ROW_MAPPER, userId);
        }
        return jdbcTemplate.query(
                "SELECT id, user_id, conversation_id, action_type, payload_json, idempotency_key, status, " +
                "result_task_id, created_at, resolved_at FROM agent_action WHERE user_id = ? AND status = ? " +
                "ORDER BY created_at DESC LIMIT 50", ROW_MAPPER, userId, status.toUpperCase());
    }
}
