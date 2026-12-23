package com.zzjiang.newai.agent;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zzjiang.newai.common.ApiException;
import com.zzjiang.newai.task.TaskDtos.TaskInput;
import com.zzjiang.newai.task.TaskService;
import com.zzjiang.newai.task.WorkTask;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Agent 写操作确认与幂等控制：
 * - propose 只保存 PENDING 草案，不写任务；
 * - confirm 事务内锁定草案并执行一次写操作；重复确认返回同一结果；
 * - 支持 CREATE / UPDATE / COMPLETE，拒绝已拒绝或已完成的非法状态流转。
 */
@Service
public class AgentActionService {

    public static final String TYPE_CREATE = "CREATE";
    public static final String TYPE_UPDATE = "UPDATE";
    public static final String TYPE_COMPLETE = "COMPLETE";
    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_CONFIRMED = "CONFIRMED";
    public static final String STATUS_REJECTED = "REJECTED";

    private final AgentActionRepository repository;
    private final TaskService taskService;
    private final ObjectMapper objectMapper;

    public AgentActionService(AgentActionRepository repository, TaskService taskService, ObjectMapper objectMapper) {
        this.repository = repository;
        this.taskService = taskService;
        this.objectMapper = objectMapper;
    }

    public AgentAction propose(long userId, Long conversationId, String actionType,
                               Map<String, Object> payload, String idempotencyKey) {
        if (userId <= 0) {
            throw new ApiException(HttpStatus.FORBIDDEN, "请先登录后再操作任务");
        }
        String type = actionType == null ? "" : actionType.trim().toUpperCase();
        if (!List.of(TYPE_CREATE, TYPE_UPDATE, TYPE_COMPLETE).contains(type)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "不支持的任务操作类型: " + actionType);
        }
        validatePayload(type, payload);
        String key = idempotencyKey == null || idempotencyKey.isBlank()
                ? UUID.randomUUID().toString()
                : idempotencyKey.trim();
        if (key.length() > 128) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "idempotencyKey 最多 128 个字符");
        }
        AgentAction existing = repository.findByIdempotencyKey(userId, key).orElse(null);
        if (existing != null) {
            return existing;
        }
        AgentAction action = new AgentAction(
                UUID.randomUUID().toString(), userId, conversationId, type, toJson(payload), key,
                STATUS_PENDING, null, LocalDateTime.now(), null);
        try {
            repository.insert(action);
            return action;
        } catch (DuplicateKeyException e) {
            return repository.findByIdempotencyKey(userId, key)
                    .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "幂等键冲突，请重试"));
        }
    }

    @Transactional
    public AgentAction confirm(long userId, String actionId) {
        AgentAction action = repository.lockByIdAndUser(actionId, userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "待确认操作不存在"));
        if (STATUS_CONFIRMED.equals(action.status())) {
            return action;
        }
        if (STATUS_REJECTED.equals(action.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "该操作已被拒绝，无法确认");
        }
        Map<String, Object> payload = fromJson(action.payloadJson());
        String resultTaskId = execute(userId, action.actionType(), payload);
        repository.updateStatus(actionId, userId, STATUS_CONFIRMED, resultTaskId, LocalDateTime.now());
        return repository.findByIdAndUser(actionId, userId).orElse(action);
    }

    @Transactional
    public AgentAction reject(long userId, String actionId) {
        AgentAction action = repository.lockByIdAndUser(actionId, userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "待确认操作不存在"));
        if (STATUS_CONFIRMED.equals(action.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "该操作已确认执行，无法拒绝");
        }
        if (STATUS_REJECTED.equals(action.status())) {
            return action;
        }
        repository.updateStatus(actionId, userId, STATUS_REJECTED, null, LocalDateTime.now());
        return repository.findByIdAndUser(actionId, userId).orElse(action);
    }

    public List<AgentAction> list(long userId, String status) {
        return repository.findByUser(userId, status);
    }

    private String execute(long userId, String actionType, Map<String, Object> payload) {
        switch (actionType) {
            case TYPE_CREATE -> {
                WorkTask created = taskService.create(userId, new TaskInput(
                        null,
                        text(payload, "title"),
                        text(payload, "note"),
                        text(payload, "tag"),
                        defaultIfBlank(text(payload, "status"), "todo"),
                        defaultIfBlank(text(payload, "priority"), "medium"),
                        null, null, null, null));
                return created.id();
            }
            case TYPE_UPDATE -> {
                String taskId = required(payload, "taskId");
                WorkTask existing = taskService.get(userId, taskId);
                String title = defaultIfBlank(text(payload, "title"), existing.title());
                String note = payload.containsKey("note") ? text(payload, "note") : existing.note();
                String tag = payload.containsKey("tag") ? text(payload, "tag") : existing.tag();
                String status = defaultIfBlank(text(payload, "status"), existing.status());
                String priority = defaultIfBlank(text(payload, "priority"), existing.priority());
                WorkTask updated = taskService.update(userId, taskId, new TaskInput(
                        existing.id(), title, note, tag, status, priority, existing.sortOrder(),
                        existing.createdAt().toString(), existing.updatedAt().toString(),
                        existing.completedAt() == null ? null : existing.completedAt().toString()));
                return updated.id();
            }
            case TYPE_COMPLETE -> {
                String taskId = required(payload, "taskId");
                WorkTask existing = taskService.get(userId, taskId);
                WorkTask updated = taskService.update(userId, taskId, new TaskInput(
                        existing.id(), existing.title(), existing.note(), existing.tag(), "done", existing.priority(),
                        existing.sortOrder(), existing.createdAt().toString(), existing.updatedAt().toString(),
                        LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)));
                return updated.id();
            }
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "不支持的任务操作类型");
        }
    }

    private void validatePayload(String type, Map<String, Object> payload) {
        if (payload == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "操作内容不能为空");
        }
        switch (type) {
            case TYPE_CREATE -> {
                if (text(payload, "title").isBlank()) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "创建任务需要 title");
                }
            }
            case TYPE_UPDATE, TYPE_COMPLETE -> {
                if (text(payload, "taskId").isBlank()) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "操作任务需要 taskId");
                }
            }
            default -> {
            }
        }
    }

    private String required(Map<String, Object> payload, String key) {
        String value = text(payload, key);
        if (value.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "缺少参数 " + key);
        }
        return value;
    }

    private String text(Map<String, Object> payload, String key) {
        Object value = payload.get(key);
        return value == null ? "" : String.valueOf(value).trim();
    }

    private String defaultIfBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private String toJson(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload == null ? Map.of() : payload);
        } catch (Exception e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "操作内容无法序列化");
        }
    }

    private Map<String, Object> fromJson(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {
            });
        } catch (Exception e) {
            return new LinkedHashMap<>();
        }
    }
}
