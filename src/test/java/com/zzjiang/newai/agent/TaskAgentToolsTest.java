package com.zzjiang.newai.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zzjiang.newai.rag.RagIndexService;
import com.zzjiang.newai.task.TaskService;
import com.zzjiang.newai.task.WorkTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TaskAgentToolsTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private TaskService taskService;
    private AgentActionService actionService;
    private AgentAuditService auditService;
    private RagIndexService ragIndexService;
    private TaskAgentTools tools;

    @BeforeEach
    void setUp() {
        taskService = mock(TaskService.class);
        actionService = mock(AgentActionService.class);
        auditService = mock(AgentAuditService.class);
        ragIndexService = mock(RagIndexService.class);
        tools = new TaskAgentTools(7L, 9L, taskService, actionService, auditService, ragIndexService, objectMapper);
    }

    @Test
    void listTasksFiltersByStatusAndLogsCall() throws Exception {
        when(taskService.list(7L)).thenReturn(List.of(
                new WorkTask("t1", 7L, "写周报", "", "工作", "todo", "high", 0,
                        LocalDateTime.now(), LocalDateTime.now(), null),
                new WorkTask("t2", 7L, "复习 RAG", "", "学习", "done", "medium", 1,
                        LocalDateTime.now(), LocalDateTime.now(), LocalDateTime.now())));

        JsonNode json = objectMapper.readTree(tools.listTasks("todo"));

        assertEquals(1, json.get("count").asInt());
        assertEquals("写周报", json.get("tasks").get(0).get("title").asText());
        verify(auditService).record(eq(7L), eq(9L), eq("listTasks"), contains("status=todo"),
                eq(true), isNull(), anyLong());
    }

    @Test
    void createTaskReturnsPendingDraftWithActionId() throws Exception {
        when(actionService.propose(eq(7L), eq(9L), eq("CREATE"), anyMap(), eq("idem-1")))
                .thenReturn(new AgentAction("act-1", 7L, 9L, "CREATE", "{\"title\":\"写周报\"}",
                        "idem-1", "PENDING", null, LocalDateTime.now(), null));

        JsonNode json = objectMapper.readTree(tools.createTask("写周报", "总结本周", "工作", "high", "idem-1"));

        assertEquals("act-1", json.get("actionId").asText());
        assertEquals("PENDING", json.get("status").asText());
        verify(taskService, never()).create(anyLong(), any());
        verify(auditService).record(eq(7L), eq(9L), eq("createTask"), contains("写周报"),
                eq(true), isNull(), anyLong());
    }

    @Test
    void confirmActionDelegatesAndLogsFailure() throws Exception {
        when(actionService.confirm(7L, "act-1"))
                .thenThrow(new RuntimeException("已拒绝"));
        JsonNode error = objectMapper.readTree(tools.confirmAction("act-1"));
        assertEquals("已拒绝", error.get("error").asText());
        verify(auditService).record(eq(7L), eq(9L), eq("confirmAction"), contains("act-1"),
                eq(false), contains("已拒绝"), anyLong());
    }

    @Test
    void guestCannotUseTaskTools() throws Exception {
        TaskAgentTools guestTools = new TaskAgentTools(0L, 9L, taskService, actionService,
                auditService, ragIndexService, objectMapper);
        JsonNode json = objectMapper.readTree(guestTools.listTasks("all"));
        assertTrue(json.has("error"));
        verify(taskService, never()).list(anyLong());
        verify(auditService).record(eq(0L), eq(9L), eq("listTasks"), anyString(),
                eq(false), anyString(), anyLong());
    }

    @Test
    void statisticsAndKnowledgeSearch() throws Exception {
        when(taskService.list(7L)).thenReturn(List.of(
                new WorkTask("t1", 7L, "A", "", "", "todo", "high", 0, LocalDateTime.now(), LocalDateTime.now(), null),
                new WorkTask("t2", 7L, "B", "", "", "done", "low", 1, LocalDateTime.now(), LocalDateTime.now(), LocalDateTime.now())));
        JsonNode stats = objectMapper.readTree(tools.getTaskStatistics());
        assertEquals(2, stats.get("total").asInt());
        assertEquals(1, stats.get("done").asInt());
        assertEquals(1, stats.get("highPriorityPending").asInt());
        assertEquals(50.0, stats.get("completionRatePercent").asDouble());

        when(ragIndexService.retrieve(7L, "权限")).thenReturn(List.of());
        JsonNode knowledge = objectMapper.readTree(tools.searchKnowledge("权限"));
        assertEquals(0, knowledge.get("count").asInt());
    }
}
