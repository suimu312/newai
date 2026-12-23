package com.zzjiang.newai.task;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 任务表数据访问：所有查询都带 user_id 条件，保证不同用户之间的数据隔离。
 */
@Repository
public class TaskRepository {

    private static final RowMapper<WorkTask> ROW_MAPPER = (rs, rowNum) -> new WorkTask(
            rs.getString("id"),
            rs.getLong("user_id"),
            rs.getString("title"),
            rs.getString("note"),
            rs.getString("tag"),
            rs.getString("status"),
            rs.getString("priority"),
            rs.getInt("sort_order"),
            toLocalDateTime(rs.getTimestamp("created_at")),
            toLocalDateTime(rs.getTimestamp("updated_at")),
            toLocalDateTime(rs.getTimestamp("completed_at"))
    );

    private final JdbcTemplate jdbcTemplate;

    public TaskRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    private static LocalDateTime toLocalDateTime(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }

    private static Timestamp toTimestamp(LocalDateTime time) {
        return time == null ? null : Timestamp.valueOf(time);
    }

    public List<WorkTask> findByUserId(long userId) {
        return jdbcTemplate.query(
                "SELECT user_id, id, title, note, tag, status, priority, sort_order, created_at, updated_at, completed_at " +
                "FROM work_task WHERE user_id = ? ORDER BY sort_order ASC, created_at ASC, id ASC",
                ROW_MAPPER, userId);
    }

    public Optional<WorkTask> findById(long userId, String id) {
        return jdbcTemplate.query(
                "SELECT user_id, id, title, note, tag, status, priority, sort_order, created_at, updated_at, completed_at " +
                "FROM work_task WHERE user_id = ? AND id = ?",
                ROW_MAPPER, userId, id).stream().findFirst();
    }

    public int nextSortOrder(long userId) {
        Integer next = jdbcTemplate.queryForObject(
                "SELECT COALESCE(MAX(sort_order), -1) + 1 FROM work_task WHERE user_id = ?",
                Integer.class, userId);
        return next == null ? 0 : next;
    }

    public void insert(WorkTask task) {
        jdbcTemplate.update(
                "INSERT INTO work_task (user_id, id, title, note, tag, status, priority, sort_order, created_at, updated_at, completed_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                task.userId(), task.id(), task.title(), task.note(), task.tag(), task.status(), task.priority(),
                task.sortOrder(), toTimestamp(task.createdAt()), toTimestamp(task.updatedAt()), toTimestamp(task.completedAt()));
    }

    public int update(WorkTask task) {
        return jdbcTemplate.update(
                "UPDATE work_task SET title = ?, note = ?, tag = ?, status = ?, priority = ?, sort_order = ?, " +
                "updated_at = ?, completed_at = ? WHERE user_id = ? AND id = ?",
                task.title(), task.note(), task.tag(), task.status(), task.priority(), task.sortOrder(),
                toTimestamp(task.updatedAt()), toTimestamp(task.completedAt()), task.userId(), task.id());
    }

    public int delete(long userId, String id) {
        return jdbcTemplate.update("DELETE FROM work_task WHERE user_id = ? AND id = ?", userId, id);
    }

    /**
     * 读取用户任务同步版本号；不存在时返回 0。
     */
    public long findVersion(long userId) {
        Long version = jdbcTemplate.query(
                "SELECT version FROM work_task_meta WHERE user_id = ?",
                rs -> rs.next() ? rs.getLong("version") : null, userId);
        return version == null ? 0L : version;
    }

    /**
     * 锁定版本行（事务内 SELECT ... FOR UPDATE）；不存在则先初始化版本 0，保证并发同步串行化。
     */
    public long lockVersion(long userId) {
        jdbcTemplate.update(
                "INSERT IGNORE INTO work_task_meta (user_id, version, updated_at) VALUES (?, 0, ?)",
                userId, Timestamp.valueOf(LocalDateTime.now()));
        Long version = jdbcTemplate.query(
                "SELECT version FROM work_task_meta WHERE user_id = ? FOR UPDATE",
                rs -> rs.next() ? rs.getLong("version") : 0L, userId);
        return version == null ? 0L : version;
    }

    public long updateVersion(long userId, long newVersion) {
        jdbcTemplate.update(
                "UPDATE work_task_meta SET version = ?, updated_at = ? WHERE user_id = ?",
                newVersion, Timestamp.valueOf(LocalDateTime.now()), userId);
        return newVersion;
    }

    /**
     * 全量替换某用户的任务：工作台以本地状态为准做同步，事务内先删后插避免半更新。
     */
    @Transactional
    public void replaceAll(long userId, List<WorkTask> tasks) {
        jdbcTemplate.update("DELETE FROM work_task WHERE user_id = ?", userId);
        if (tasks.isEmpty()) {
            return;
        }
        jdbcTemplate.batchUpdate(
                "INSERT INTO work_task (user_id, id, title, note, tag, status, priority, sort_order, created_at, updated_at, completed_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                tasks.stream().map(task -> new Object[]{
                        task.userId(), task.id(), task.title(), task.note(), task.tag(), task.status(), task.priority(),
                        task.sortOrder(), toTimestamp(task.createdAt()), toTimestamp(task.updatedAt()), toTimestamp(task.completedAt())
                }).toList());
    }
}
