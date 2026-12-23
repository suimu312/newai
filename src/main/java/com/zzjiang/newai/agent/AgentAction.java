package com.zzjiang.newai.agent;

import java.time.LocalDateTime;

/**
 * Agent 写操作确认单：AI 只能先生成 PENDING 草案，用户确认后才执行任务写操作。
 */
public record AgentAction(
        String id,
        long userId,
        Long conversationId,
        String actionType,
        String payloadJson,
        String idempotencyKey,
        String status,
        String resultTaskId,
        LocalDateTime createdAt,
        LocalDateTime resolvedAt
) {
}
