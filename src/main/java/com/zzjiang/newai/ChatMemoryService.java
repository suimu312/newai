package com.zzjiang.newai;

import com.zzjiang.newai.memory.RedisCachedChatMemoryStore;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 手工版多轮对话服务：演示 ChatMemory 底层原理。
 * 记忆由 MessageWindowChatMemory 管理，底层持久化到 MySQL，进程重启后仍可恢复。
 */
@Service
@Slf4j
public class ChatMemoryService {

    private static final String DEFAULT_MEMORY_ID = "chat-memory-service";

    private static final String SYSTEM_MESSAGE = """
            你是编程领域的小助手，帮助用户解答编程学习和求职面试相关的问题，并给出建议。重点关注 4 个方向：
            1. 规划清晰的编程学习路线
            2. 提供项目学习建议
            3. 给出程序员求职全流程指南（比如简历优化、投递技巧）
            4. 分享高频面试题和面试技巧
            请用简洁易懂的语言回答，助力用户高效学习与求职。
            """;

    @Resource
    private ChatModel qwchatModel;

    @Resource
    private RedisCachedChatMemoryStore chatMemoryStore;

    public String chatwithMemory(String message) {
        MessageWindowChatMemory memory = MessageWindowChatMemory.builder()
                .id(DEFAULT_MEMORY_ID)
                .maxMessages(20)
                .chatMemoryStore(chatMemoryStore)
                .build();

        // 首次对话注入系统提示词（从持久化 store 恢复时不再重复注入）
        if (memory.messages().isEmpty()) {
            memory.add(SystemMessage.from(SYSTEM_MESSAGE));
        }

        memory.add(UserMessage.from(message));

        ChatResponse chatResponse = qwchatModel.chat(memory.messages());
        AiMessage aiMessage = chatResponse.aiMessage();

        memory.add(aiMessage);

        log.info("AI response: {}", aiMessage.text());
        return aiMessage.text();
    }

}
