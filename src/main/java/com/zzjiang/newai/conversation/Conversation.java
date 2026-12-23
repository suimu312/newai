package com.zzjiang.newai.conversation;

import java.time.LocalDateTime;

/**
 * 对话会话：ownerType=USER/GUEST，ownerKey=userId 或 guestId；会话 id 同时作为 LangChain4j memoryId。
 */
public record Conversation(
        long id,
        String ownerType,
        String ownerKey,
        String title,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public boolean ownedBy(String type, String key) {
        return ownerType.equals(type) && ownerKey.equals(key);
    }
}
