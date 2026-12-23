package com.zzjiang.newai.task;

import java.time.LocalDateTime;

/**
 * 工作台任务实体：对应 work_task 表，按 userId 隔离。
 */
public record WorkTask(
        String id,
        long userId,
        String title,
        String note,
        String tag,
        String status,
        String priority,
        int sortOrder,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        LocalDateTime completedAt
) {
}
