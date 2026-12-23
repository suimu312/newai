package com.zzjiang.newai.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zzjiang.newai.rag.RagIndexService;
import com.zzjiang.newai.task.TaskService;
import com.zzjiang.newai.task.WorkTask;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.rag.content.Content;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 任务业务 Agent 工具集：
 * - 读工具：listTasks / getTaskStatistics / generateDailyReport / searchKnowledge；
 * - 写工具：createTask / updateTask / completeTask 只生成 PENDING 草案，必须再调用 confirmAction 才真正落库；
 * - 每次调用写入 agent_tool_log 审计日志；idempotencyKey 保证重复提案幂等。
 * 每个工具实例绑定当前请求的 userId 与 conversationId，模型无法越权访问他人任务。
 */
public class TaskAgentTools {

    private final long userId;
    private final Long conversationId;
    private final TaskService taskService;
    private final AgentActionService actionService;
    private final AgentAuditService auditService;
    private final RagIndexService ragIndexService;
    private final ObjectMapper objectMapper;

    public TaskAgentTools(long userId, Long conversationId, TaskService taskService,
                          AgentActionService actionService, AgentAuditService auditService,
                          RagIndexService ragIndexService, ObjectMapper objectMapper) {
        this.userId = userId;
        this.conversationId = conversationId;
        this.taskService = taskService;
        this.actionService = actionService;
        this.auditService = auditService;
        this.ragIndexService = ragIndexService;
        this.objectMapper = objectMapper;
    }

    @Tool("查询当前用户的任务列表，可按状态过滤：all/todo/doing/done")
    public String listTasks(@P("status") String status) {
        return logged("listTasks", "status=" + status, () -> {
            requireUser();
            List<WorkTask> tasks = taskService.list(userId);
            String filter = status == null ? "" : status.trim().toLowerCase();
            List<Map<String, Object>> result = tasks.stream()
                    .filter(task -> filter.isBlank() || "all".equals(filter) || task.status().equals(filter))
                    .map(this::taskView)
                    .toList();
            return toJson(Map.of("count", result.size(), "tasks", result));
        });
    }

    @Tool("统计当前用户任务数量：待办、进行中、已完成、高优先级未完成数量与完成率")
    public String getTaskStatistics() {
        return logged("getTaskStatistics", "", () -> {
            requireUser();
            List<WorkTask> tasks = taskService.list(userId);
            long todo = tasks.stream().filter(task -> "todo".equals(task.status())).count();
            long doing = tasks.stream().filter(task -> "doing".equals(task.status())).count();
            long done = tasks.stream().filter(task -> "done".equals(task.status())).count();
            long highPending = tasks.stream()
                    .filter(task -> "high".equals(task.priority()) && !"done".equals(task.status())).count();
            double completionRate = tasks.isEmpty() ? 0.0 : Math.round(done * 1000.0 / tasks.size()) / 10.0;
            Map<String, Object> stats = new LinkedHashMap<>();
            stats.put("total", tasks.size());
            stats.put("todo", todo);
            stats.put("doing", doing);
            stats.put("done", done);
            stats.put("highPriorityPending", highPending);
            stats.put("completionRatePercent", completionRate);
            return toJson(stats);
        });
    }

    @Tool("根据当前用户今天的任务生成日报，包含各状态任务标题与高优先级提醒")
    public String generateDailyReport() {
        return logged("generateDailyReport", "", () -> {
            requireUser();
            List<WorkTask> tasks = taskService.list(userId);
            List<String> todo = tasks.stream().filter(t -> "todo".equals(t.status())).map(WorkTask::title).toList();
            List<String> doing = tasks.stream().filter(t -> "doing".equals(t.status())).map(WorkTask::title).toList();
            List<String> done = tasks.stream().filter(t -> "done".equals(t.status())).map(WorkTask::title).toList();
            List<String> high = tasks.stream()
                    .filter(t -> "high".equals(t.priority()) && !"done".equals(t.status()))
                    .map(WorkTask::title).toList();
            Map<String, Object> report = new LinkedHashMap<>();
            report.put("date", LocalDate.now().toString());
            report.put("todo", todo);
            report.put("doing", doing);
            report.put("done", done);
            report.put("highPriorityPending", high);
            report.put("summary", "今天共 " + tasks.size() + " 项任务，已完成 " + done.size()
                    + " 项，进行中 " + doing.size() + " 项，待办 " + todo.size() + " 项。");
            return toJson(report);
        });
    }

    @Tool("检索当前用户的个人知识库，返回最相关片段")
    public String searchKnowledge(@P("query") String query) {
        return logged("searchKnowledge", "query=" + query, () -> {
            if (userId <= 0) {
                return toJson(Map.of("error", "游客不能访问个人知识库，请先登录"));
            }
            List<Content> contents = ragIndexService.retrieve(userId, query);
            List<String> snippets = contents.stream()
                    .map(content -> content.textSegment().text())
                    .map(text -> text.length() > 240 ? text.substring(0, 240) + "…" : text)
                    .toList();
            return toJson(Map.of("count", snippets.size(), "snippets", snippets));
        });
    }

    @Tool("提交创建任务草案（不会直接写入数据库，需要用户确认后调用 confirmAction）")
    public String createTask(@P("title") String title,
                             @P("note") String note,
                             @P("tag") String tag,
                             @P("priority") String priority,
                             @P("idempotencyKey") String idempotencyKey) {
        return logged("createTask", "title=" + title, () -> {
            requireUser();
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("title", title);
            payload.put("note", note == null ? "" : note);
            payload.put("tag", tag == null ? "" : tag);
            payload.put("priority", priority == null || priority.isBlank() ? "medium" : priority);
            AgentAction action = actionService.propose(userId, conversationId, AgentActionService.TYPE_CREATE,
                    payload, idempotencyKey);
            return pendingView(action, "已生成创建任务草案，请向用户展示摘要并等待用户回复“确认”后再调用 confirmAction。");
        });
    }

    @Tool("提交更新任务草案（不会直接写入数据库，需要用户确认后调用 confirmAction）")
    public String updateTask(@P("taskId") String taskId,
                             @P("title") String title,
                             @P("note") String note,
                             @P("tag") String tag,
                             @P("status") String status,
                             @P("priority") String priority,
                             @P("idempotencyKey") String idempotencyKey) {
        return logged("updateTask", "taskId=" + taskId, () -> {
            requireUser();
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("taskId", taskId);
            if (title != null && !title.isBlank()) payload.put("title", title);
            if (note != null && !note.isBlank()) payload.put("note", note);
            if (tag != null && !tag.isBlank()) payload.put("tag", tag);
            if (status != null && !status.isBlank()) payload.put("status", status);
            if (priority != null && !priority.isBlank()) payload.put("priority", priority);
            AgentAction action = actionService.propose(userId, conversationId, AgentActionService.TYPE_UPDATE,
                    payload, idempotencyKey);
            return pendingView(action, "已生成更新任务草案，请向用户展示摘要并等待用户回复“确认”后再调用 confirmAction。");
        });
    }

    @Tool("提交完成任务草案（不会直接写入数据库，需要用户确认后调用 confirmAction）")
    public String completeTask(@P("taskId") String taskId,
                               @P("idempotencyKey") String idempotencyKey) {
        return logged("completeTask", "taskId=" + taskId, () -> {
            requireUser();
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("taskId", taskId);
            AgentAction action = actionService.propose(userId, conversationId, AgentActionService.TYPE_COMPLETE,
                    payload, idempotencyKey);
            return pendingView(action, "已生成完成任务草案，请向用户展示摘要并等待用户回复“确认”后再调用 confirmAction。");
        });
    }

    @Tool("确认执行待确认的任务草案；重复确认幂等，不会重复创建或修改任务")
    public String confirmAction(@P("actionId") String actionId) {
        return logged("confirmAction", "actionId=" + actionId, () -> {
            requireUser();
            AgentAction action = actionService.confirm(userId, actionId);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("actionId", action.id());
            result.put("status", action.status());
            result.put("actionType", action.actionType());
            result.put("resultTaskId", action.resultTaskId());
            result.put("message", "操作已确认并执行，工作台任务已更新。");
            return toJson(result);
        });
    }

    @Tool("拒绝待确认的任务草案")
    public String rejectAction(@P("actionId") String actionId) {
        return logged("rejectAction", "actionId=" + actionId, () -> {
            requireUser();
            AgentAction action = actionService.reject(userId, actionId);
            return toJson(Map.of("actionId", action.id(), "status", action.status(), "message", "已拒绝该操作"));
        });
    }

    private String pendingView(AgentAction action, String message) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("actionId", action.id());
        result.put("status", action.status());
        result.put("actionType", action.actionType());
        result.put("payload", action.payloadJson());
        result.put("message", message);
        return toJson(result);
    }

    private Map<String, Object> taskView(WorkTask task) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", task.id());
        map.put("title", task.title());
        map.put("note", task.note());
        map.put("tag", task.tag());
        map.put("status", task.status());
        map.put("priority", task.priority());
        return map;
    }

    private void requireUser() {
        if (userId <= 0) {
            throw new IllegalStateException("游客不能访问个人任务，请先登录");
        }
    }

    private String logged(String toolName, String argsSummary, Supplier<String> action) {
        long start = System.currentTimeMillis();
        try {
            String result = action.get();
            auditService.record(userId, conversationId, toolName, argsSummary, true, null,
                    System.currentTimeMillis() - start);
            return result;
        } catch (Exception e) {
            auditService.record(userId, conversationId, toolName, argsSummary, false, e.getMessage(),
                    System.currentTimeMillis() - start);
            Map<String, Object> error = new LinkedHashMap<>();
            error.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            return toJson(error);
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "{\"error\":\"序列化失败\"}";
        }
    }
}
