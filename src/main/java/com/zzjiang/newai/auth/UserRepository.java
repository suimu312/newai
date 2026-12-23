package com.zzjiang.newai.auth;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 用户表访问：只使用 JdbcTemplate，保持与项目现有数据访问方式一致。
 */
@Repository
public class UserRepository {

    private final JdbcTemplate jdbcTemplate;

    public UserRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public Optional<AppUser> findByUsername(String username) {
        return jdbcTemplate.query(
                "SELECT id, username, password_hash, display_name FROM app_user WHERE username = ?",
                rs -> {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(new AppUser(
                            rs.getLong("id"),
                            rs.getString("username"),
                            rs.getString("password_hash"),
                            rs.getString("display_name")));
                },
                username);
    }

    public Optional<AppUser> findById(long id) {
        return jdbcTemplate.query(
                "SELECT id, username, password_hash, display_name FROM app_user WHERE id = ?",
                rs -> {
                    if (!rs.next()) {
                        return Optional.empty();
                    }
                    return Optional.of(new AppUser(
                            rs.getLong("id"),
                            rs.getString("username"),
                            rs.getString("password_hash"),
                            rs.getString("display_name")));
                },
                id);
    }

    public AppUser insert(String username, String passwordHash, String displayName) {
        jdbcTemplate.update(
                "INSERT INTO app_user (username, password_hash, display_name, created_at) VALUES (?, ?, ?, ?)",
                username, passwordHash, displayName, Timestamp.valueOf(LocalDateTime.now()));
        return findByUsername(username).orElseThrow();
    }
}
