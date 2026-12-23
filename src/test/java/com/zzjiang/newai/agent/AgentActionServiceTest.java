package com.zzjiang.newai.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zzjiang.newai.common.ApiException;
import com.zzjiang.newai.task.TaskService;
import com.zzjiang.newai.task.WorkTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Agent 写操作确认与幂等控制测试。
 */
class AgentActionServiceTest {

    private AgentActionRepository repository;
    private TaskService taskService;
    private AgentActionService service;

    @BeforeEach
    void setUp() {
        repository = mock(AgentActionRepository.class);
        taskService = mock(TaskService.class);
        service = new AgentActionService(repository, taskService, new ObjectMapper());
    }

    @Test
    void proposeOnlyCreatesPendingDraftAndDoesNotWriteTask() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("title", "复习 RAG");
        payload.put("priority", "high");

        AgentAction action = service.propose(1L, 9L, "CREATE", payload, "idem-1");

        assertEquals("PENDING", action.status());
        assertEquals("CREATE", action.actionType());
        verify(repository).insert(any(AgentAction.class));
        verifyNoInteractions(taskService);
    }

    @Test
    void proposeWithSameIdempotencyKeyReturnsExistingDraft() {
        AgentAction existing = new AgentAction("a1", 1L, 9L, "CREATE", "{}", "idem-1", "PENDING",
                null, LocalDateTime.now(), null);
        when(repository.findByIdempotencyKey(1L, "idem-1")).thenReturn(Optional.of(existing));

        AgentAction action = service.propose(1L, 9L, "CREATE", Map.of("title", "复习 RAG"), "idem-1");

        assertEquals("a1", action.id());
        verify(repository, never()).insert(any());
    }

    @Test
    void confirmExecutesCreateOnceAndIsIdempotent() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("title", "复习 RAG");
        payload.put("priority", "high");
        AgentAction pending = new AgentAction("a2", 1L, 9L, "CREATE",
                "{\"title\":\"复习 RAG\",\"priority\":\"high\"}", "idem-2", "PENDING", null, LocalDateTime.now(), null);
        when(repository.lockByIdAndUser("a2", 1L)).thenReturn(Optional.of(pending));
        WorkTask created = new WorkTask("t1", 1L, "复习 RAG", "", "", "todo", "high", 0,
                LocalDateTime.now(), LocalDateTime.now(), null);
        when(taskService.create(eq(1L), any())).thenReturn(created);
        AgentAction confirmed = new AgentAction("a2", 1L, 9L, "CREATE", pending.payloadJson(), "idem-2",
                "CONFIRMED", "t1", pending.createdAt(), LocalDateTime.now());
        when(repository.findByIdAndUser("a2", 1L)).thenReturn(Optional.of(confirmed));

        AgentAction result = service.confirm(1L, "a2");
        assertEquals("CONFIRMED", result.status());
        assertEquals("t1", result.resultTaskId());
        verify(taskService, times(1)).create(eq(1L), any());
        verify(repository).updateStatus(eq("a2"), eq(1L), eq("CONFIRMED"), eq("t1"), any());

        // 重复确认：直接返回已确认结果，不再写任务
        when(repository.lockByIdAndUser("a2", 1L)).thenReturn(Optional.of(confirmed));
        AgentAction repeated = service.confirm(1L, "a2");
        assertEquals("t1", repeated.resultTaskId());
        verify(taskService, times(1)).create(eq(1L), any());
    }

    @Test
    void confirmCompleteUpdatesTaskToDone() {
        AgentAction pending = new AgentAction("a3", 1L, 9L, "COMPLETE", "{\"taskId\":\"t1\"}",
                "idem-3", "PENDING", null, LocalDateTime.now(), null);
        when(repository.lockByIdAndUser("a3", 1L)).thenReturn(Optional.of(pending));
        WorkTask existing = new WorkTask("t1", 1L, "复习 RAG", "note", "学习", "doing", "high", 0,
                LocalDateTime.now(), LocalDateTime.now(), null);
        when(taskService.get(1L, "t1")).thenReturn(existing);
        when(taskService.update(eq(1L), eq("t1"), any())).thenReturn(existing);
        when(repository.findByIdAndUser("a3", 1L)).thenReturn(Optional.of(
                new AgentAction("a3", 1L, 9L, "COMPLETE", pending.payloadJson(), "idem-3",
                        "CONFIRMED", "t1", pending.createdAt(), LocalDateTime.now())));

        AgentAction result = service.confirm(1L, "a3");

        assertEquals("CONFIRMED", result.status());
        verify(taskService).update(eq(1L), eq("t1"), argThat(input -> "done".equals(input.status())
                && input.completedAt() != null));
    }

    @Test
    void cannotConfirmOtherUsersAction() {
        when(repository.lockByIdAndUser("other", 1L)).thenReturn(Optional.empty());
        ApiException error = assertThrows(ApiException.class, () -> service.confirm(1L, "other"));
        assertEquals(HttpStatus.NOT_FOUND, error.getStatus());
    }

    @Test
    void rejectPreventsLaterConfirm() {
        AgentAction pending = new AgentAction("a4", 1L, 9L, "CREATE", "{\"title\":\"x\"}",
                "idem-4", "PENDING", null, LocalDateTime.now(), null);
        when(repository.lockByIdAndUser("a4", 1L)).thenReturn(Optional.of(pending));
        when(repository.findByIdAndUser("a4", 1L)).thenReturn(Optional.of(
                new AgentAction("a4", 1L, 9L, "CREATE", pending.payloadJson(), "idem-4",
                        "REJECTED", null, pending.createdAt(), LocalDateTime.now())));

        AgentAction rejected = service.reject(1L, "a4");
        assertEquals("REJECTED", rejected.status());
        verify(taskService, never()).create(anyLong(), any());

        when(repository.lockByIdAndUser("a4", 1L)).thenReturn(Optional.of(rejected));
        ApiException error = assertThrows(ApiException.class, () -> service.confirm(1L, "a4"));
        assertEquals(HttpStatus.CONFLICT, error.getStatus());
    }
}
