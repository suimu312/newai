package com.zzjiang.newai.rag;

import java.time.LocalDateTime;

/**
 * RAG 知识库文档：按 user_id 隔离，content_hash 用于同用户内容去重。
 */
public record RagDocument(
        long id,
        long userId,
        String title,
        String source,
        String content,
        String contentHash,
        int version,
        LocalDateTime createdAt
) {
}
