package com.zzjiang.newai;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
@Slf4j
public class ChatMemoryService {

    @Resource
    private ChatModel qwchatModel;

    private static final String SYSTEM_MESSAGE = """
            你是编程领域的小助手，帮助用户解答编程学习和求职面试相关的问题，并给出建议。重点关注 4 个方向：
            1. 规划清晰的编程学习路线
            2. 提供项目学习建议
            3. 给出程序员求职全流程指南（比如简历优化、投递技巧）
            4. 分享高频面试题和面试技巧
            请用简洁易懂的语言回答，助力用户高效学习与求职。
            """;

    private final List<ChatMessage> memory = new ArrayList<>();

    public String chatwithMemory(String message) {
        // first request only
        if (memory.isEmpty()) {
            memory.add(SystemMessage.from(SYSTEM_MESSAGE));
        }

        // add user message to memory
        memory.add(UserMessage.from(message));

        // chat with memory
        ChatResponse chatResponse = qwchatModel.chat(memory);
        AiMessage aiMessage = chatResponse.aiMessage();

        // save ai message to memory
        memory.add(aiMessage);

        log.info("AI response: {}", aiMessage.text());
        return aiMessage.text();
    }

}
