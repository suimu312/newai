package com.zzjiang.newai.task;

import com.zzjiang.newai.common.ApiException;
import com.zzjiang.newai.task.TaskDtos.TaskInput;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 任务业务逻辑：字段归一化、状态/时间联动、全量同步。
 */
@Service
public class TaskService {

    private static final Pattern ID_PATTERN = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final Set<String> STATUSES = Set.of("todo", "doing", "done");
    private static final Set<String> PRIORITIES = Set.of("low", "medium", "high");

    private final TaskRepository taskRepository;

    public TaskService(TaskRepository taskRepository) {
        this.taskRepository = taskRepository;
    }

    public List<WorkTask> list(long userId) {
        return taskRepository.findByUserId(userId);
    }

    public WorkTask get(long userId, String id) {
        return taskRepository.findById(userId, id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "任务不存在"));
    }

    public long currentVersion(long userId) {
        return taskRepository.findVersion(userId);
    }

    public TaskDtos.TaskSnapshot snapshot(long userId) {
        return new TaskDtos.TaskSnapshot(list(userId), currentVersion(userId));
    }

    public WorkTask create(long userId, TaskInput input) {
        String id = normalizeId(input.id());
        if (taskRepository.findById(userId, id).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "任务 id 已存在");
        }
        LocalDateTime now = LocalDateTime.now();
        int sortOrder = input.sortOrder() != null ? input.sortOrder() : taskRepository.nextSortOrder(userId);
        WorkTask task = buildTask(userId, id, input, sortOrder, parseTime(input.createdAt(), now), now);
        taskRepository.insert(task);
        return taskRepository.findById(userId, id).orElse(task);
    }

    public WorkTask update(long userId, String id, TaskInput input) {
        WorkTask existing = taskRepository.findById(userId, id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "任务不存在"));
        LocalDateTime now = LocalDateTime.now();
        int sortOrder = input.sortOrder() != null ? input.sortOrder() : existing.sortOrder();
        WorkTask updated = buildTask(userId, existing.id(), input, sortOrder, existing.createdAt(), now);
        taskRepository.update(updated);
        return taskRepository.findById(userId, id).orElse(updated);
    }

    public void delete(long userId, String id) {
        if (taskRepository.delete(userId, id) == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "任务不存在");
        }
    }

    /**
     * 全量同步：以客户端数组顺序作为看板顺序，保留客户端生成的 id 与创建时间。
     */
    @Transactional
    public List<WorkTask> sync(long userId, List<TaskInput> inputs) {
        return syncVersioned(userId, inputs, null).tasks();
    }

    /**
     * 带乐观锁的全量同步：baseVersion 与当前版本不一致时返回 409，客户端应拉取最新快照后再操作。
     * baseVersion 为 null 时兼容旧客户端，不做版本校验。
     */
    @Transactional
    public TaskDtos.SyncResponse syncVersioned(long userId, List<TaskInput> inputs, Long baseVersion) {
        if (inputs == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "tasks 不能为空");
        }
        if (inputs.size() > 500) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "单次最多同步 500 条任务");
        }
        long currentVersion = taskRepository.lockVersion(userId);
        if (baseVersion != null && baseVersion != currentVersion) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "任务已在其他设备更新（当前版本 " + currentVersion + "），请刷新后再同步");
        }
        LocalDateTime now = LocalDateTime.now();
        Set<String> usedIds = new HashSet<>();
        List<WorkTask> tasks = new ArrayList<>(inputs.size());
        for (int i = 0; i < inputs.size(); i++) {
            TaskInput input = inputs.get(i);
            String id = normalizeId(input.id());
            while (!usedIds.add(id)) {
                id = UUID.randomUUID().toString();
            }
            LocalDateTime createdAt = parseTime(input.createdAt(), now);
            tasks.add(buildTask(userId, id, input, i, createdAt, now));
        }
        taskRepository.replaceAll(userId, tasks);
        long nextVersion = taskRepository.updateVersion(userId, currentVersion + 1);
        return new TaskDtos.SyncResponse(taskRepository.findByUserId(userId), nextVersion);
    }

    private WorkTask buildTask(long userId, String id, TaskInput input, int sortOrder,
                               LocalDateTime createdAt, LocalDateTime now) {
        String title = input.title() == null ? "" : input.title().trim();
        if (title.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "任务标题不能为空");
        }
        if (title.length() > 120) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "任务标题最多 120 个字符");
        }
        String note = input.note() == null ? "" : input.note().trim();
        if (note.length() > 500) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "备注最多 500 个字符");
        }
        String tag = input.tag() == null ? "" : input.tag().trim();
        if (tag.length() > 40) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "标签最多 40 个字符");
        }
        String status = input.status() == null ? "todo" : input.status();
        if (!STATUSES.contains(status)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "任务状态只能是 todo/doing/done");
        }
        String priority = input.priority() == null ? "medium" : input.priority();
        if (!PRIORITIES.contains(priority)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "优先级只能是 low/medium/high");
        }
        LocalDateTime completedAt = null;
        if ("done".equals(status)) {
            completedAt = parseTime(input.completedAt(), now);
        }
        return new WorkTask(
                id,
                userId,
                title,
                note,
                tag,
                status,
                priority,
                sortOrder,
                createdAt,
                now,
                completedAt
        );
    }

    private String normalizeId(String raw) {
        if (raw == null || raw.isBlank()) {
            return UUID.randomUUID().toString();
        }
        String id = raw.trim();
        if (!ID_PATTERN.matcher(id).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "任务 id 只能包含字母、数字、下划线和短横线");
        }
        return id;
    }

    private LocalDateTime parseTime(String raw, LocalDateTime fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String value = raw.trim();
        try {
            return LocalDateTime.parse(value);
        } catch (DateTimeParseException ignored) {
            try {
                return OffsetDateTime.parse(value).toLocalDateTime();
            } catch (DateTimeParseException ignoredAgain) {
                return fallback;
            }
        }
    }
}
