package com.zzjiang.newai.task;

import java.util.List;

/**
 * 任务接口的请求/响应模型（字段校验在 TaskService 中完成）。
 */
public final class TaskDtos {

    private TaskDtos() {
    }

    public record TaskInput(
            String id,
            String title,
            String note,
            String tag,
            String status,
            String priority,
            Integer sortOrder,
            String createdAt,
            String updatedAt,
            String completedAt
    ) {
    }

    public record SyncRequest(List<TaskInput> tasks, Long baseVersion) {
    }

    public record SyncResponse(List<WorkTask> tasks, long version) {
    }

    public record TaskSnapshot(List<WorkTask> tasks, long version) {
    }
}
