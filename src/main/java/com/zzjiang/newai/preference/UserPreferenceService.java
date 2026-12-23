package com.zzjiang.newai.preference;

import com.zzjiang.newai.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDateTime;

/**
 * 用户级 AI 偏好持久化：回复语言、风格、补充要求，注入系统提示词。
 */
@Service
public class UserPreferenceService {

    private final JdbcTemplate jdbcTemplate;

    public UserPreferenceService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public UserPreference get(long userId) {
        return jdbcTemplate.query(
                "SELECT response_language, style, custom_prompt, updated_at FROM user_preference WHERE user_id = ?",
                rs -> rs.next()
                        ? new UserPreference(rs.getString("response_language"), rs.getString("style"),
                        rs.getString("custom_prompt"), rs.getTimestamp("updated_at").toLocalDateTime().toString())
                        : new UserPreference("zh-CN", "balanced", "", null),
                userId);
    }

    public UserPreference save(long userId, String language, String style, String customPrompt) {
        String cleanLanguage = normalize(language, "zh-CN", 16, "回复语言最多 16 个字符");
        String cleanStyle = normalize(style, "balanced", 32, "风格最多 32 个字符");
        String cleanPrompt = normalize(customPrompt, "", 500, "补充要求最多 500 个字符");
        LocalDateTime now = LocalDateTime.now();
        jdbcTemplate.update(
                "INSERT INTO user_preference (user_id, response_language, style, custom_prompt, updated_at) " +
                "VALUES (?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE response_language = VALUES(response_language), " +
                "style = VALUES(style), custom_prompt = VALUES(custom_prompt), updated_at = VALUES(updated_at)",
                userId, cleanLanguage, cleanStyle, cleanPrompt, Timestamp.valueOf(now));
        return new UserPreference(cleanLanguage, cleanStyle, cleanPrompt, now.toString());
    }

    public String promptAppendix(long userId) {
        if (userId <= 0) {
            return "";
        }
        UserPreference preference = get(userId);
        StringBuilder sb = new StringBuilder();
        sb.append("【用户偏好】回复语言：").append(preference.language())
                .append("；回答风格：").append(preference.style());
        if (preference.customPrompt() != null && !preference.customPrompt().isBlank()) {
            sb.append("；补充要求：").append(preference.customPrompt());
        }
        return sb.toString();
    }

    private String normalize(String value, String fallback, int maxLength, String errorMessage) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        String clean = value.trim();
        if (clean.length() > maxLength) {
            throw new ApiException(HttpStatus.BAD_REQUEST, errorMessage);
        }
        return clean;
    }

    public record UserPreference(String language, String style, String customPrompt, String updatedAt) {
    }
}
