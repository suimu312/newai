package com.zzjiang.newai.task;

import com.zzjiang.newai.common.ApiException;
import com.zzjiang.newai.task.TaskDtos.TaskInput;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class TaskServiceTest {

    private TaskRepository taskRepository;
    private TaskService taskService;

    @BeforeEach
    void setUp() {
        taskRepository = mock(TaskRepository.class);
        taskService = new TaskService(taskRepository);
    }

    @Test
    @SuppressWarnings("unchecked")
    void syncNormalizesOrderStatusAndDuplicateIds() {
        List<TaskInput> inputs = List.of(
                new TaskInput("dup", "写周报", " 总结本周 ", "工作", "todo", null, null, "2026-01-01T10:00:00", null, null),
                new TaskInput("dup", "复习 RAG", null, null, "done", "high", null, null, null, null)
        );
        when(taskRepository.findByUserId(9L)).thenReturn(List.of());

        taskService.sync(9L, inputs);

        ArgumentCaptor<List<WorkTask>> captor = ArgumentCaptor.forClass(List.class);
        verify(taskRepository).replaceAll(eq(9L), captor.capture());
        List<WorkTask> saved = captor.getValue();
        assertEquals(2, saved.size());
        assertEquals(0, saved.get(0).sortOrder());
        assertEquals(1, saved.get(1).sortOrder());
        assertEquals("写周报", saved.get(0).title());
        assertEquals("总结本周", saved.get(0).note());
        assertEquals("medium", saved.get(0).priority());
        assertEquals("done", saved.get(1).status());
        assertNotNull(saved.get(1).completedAt());
        assertNotEquals(saved.get(0).id(), saved.get(1).id(), "重复 id 应自动重新生成");
        assertTrue(saved.stream().allMatch(task -> task.userId() == 9L));
    }

    @Test
    void syncRejectsInvalidPayload() {
        assertEquals(HttpStatus.BAD_REQUEST,
                assertThrows(ApiException.class, () -> taskService.sync(1L, null)).getStatus());
        assertEquals(HttpStatus.BAD_REQUEST,
                assertThrows(ApiException.class, () -> taskService.sync(1L,
                        java.util.Collections.nCopies(501, new TaskInput(null, "x", null, null, null, null, null, null, null, null)))).getStatus());
        assertEquals(HttpStatus.BAD_REQUEST,
                assertThrows(ApiException.class, () -> taskService.sync(1L,
                        List.of(new TaskInput(null, "x", null, null, "unknown", null, null, null, null, null)))).getStatus());
        assertEquals(HttpStatus.BAD_REQUEST,
                assertThrows(ApiException.class, () -> taskService.sync(1L,
                        List.of(new TaskInput("bad id!", "x", null, null, null, null, null, null, null, null)))).getStatus());
    }

    @Test
    void updateKeepsCreatedAtAndChecksOwnership() {
        LocalDateTime createdAt = LocalDateTime.of(2026, 1, 1, 9, 0);
        WorkTask existing = new WorkTask("t1", 3L, "旧标题", "", "", "todo", "low", 2, createdAt, createdAt, null);
        // 第一次查询返回旧实体，update 之后查询返回更新后的实体
        List<WorkTask> updatedHolder = new ArrayList<>();
        when(taskRepository.update(any(WorkTask.class))).thenAnswer(invocation -> {
            updatedHolder.add(invocation.getArgument(0));
            return 1;
        });
        when(taskRepository.findById(3L, "t1")).thenAnswer(invocation ->
                updatedHolder.isEmpty() ? Optional.of(existing) : Optional.of(updatedHolder.get(0)));

        WorkTask updated = taskService.update(3L, "t1",
                new TaskInput("t1", "新标题", "备注", "学习", "done", "high", null, null, null, null));

        assertEquals("新标题", updated.title());
        assertEquals(createdAt, updated.createdAt());
        assertEquals(2, updated.sortOrder());
        assertNotNull(updated.completedAt());
        assertEquals(3L, updated.userId());

        ApiException missing = assertThrows(ApiException.class,
                () -> taskService.update(99L, "missing", new TaskInput("missing", "x", null, null, null, null, null, null, null, null)));
        assertEquals(HttpStatus.NOT_FOUND, missing.getStatus());
    }

    @Test
    void deleteThrowsWhenNotFound() {
        when(taskRepository.delete(anyLong(), anyString())).thenReturn(0);
        ApiException error = assertThrows(ApiException.class, () -> taskService.delete(1L, "missing"));
        assertEquals(HttpStatus.NOT_FOUND, error.getStatus());
    }
}
