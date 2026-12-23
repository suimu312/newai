package com.zzjiang.newai.agent;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Agent 工具调用审计：记录每次工具调用的参数摘要、成功/失败、耗时，便于排查与答辩展示。
 */
@Service
public class AgentAuditService {

    private final JdbcTemplate jdbcTemplate;

    public AgentAuditService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void record(long userId, Long conversationId, String toolName, String argsSummary,
                       boolean success, String errorMessage, long durationMs) {
        try {
            jdbcTemplate.update(
                    "INSERT INTO agent_tool_log (user_id, conversation_id, tool_name, args_summary, success, " +
                    "error_message, duration_ms, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    userId, conversationId, toolName, truncate(argsSummary, 500), success ? 1 : 0,
                    truncate(errorMessage, 300), (int) Math.min(Integer.MAX_VALUE, durationMs),
                    Timestamp.valueOf(LocalDateTime.now()));
        } catch (Exception ignored) {
            // 审计失败不影响主流程
        }
    }

    public List<Map<String, Object>> recent(long userId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        return jdbcTemplate.query(
                "SELECT tool_name, args_summary, success, error_message, duration_ms, conversation_id, created_at " +
                "FROM agent_tool_log WHERE user_id = ? ORDER BY id DESC LIMIT ?",
                (rs, rowNum) -> Map.of(
                        "toolName", rs.getString("tool_name"),
                        "argsSummary", rs.getString("args_summary"),
                        "success", rs.getInt("success") == 1,
                        "errorMessage", rs.getString("error_message") == null ? "" : rs.getString("error_message"),
                        "durationMs", rs.getInt("duration_ms"),
                        "conversationId", rs.getObject("conversation_id") == null ? 0L : rs.getLong("conversation_id"),
                        "createdAt", rs.getTimestamp("created_at").toLocalDateTime().toString()),
                userId, safeLimit);
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() > max ? value.substring(0, max) : value;
    }
}
