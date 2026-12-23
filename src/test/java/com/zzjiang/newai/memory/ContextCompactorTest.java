package com.zzjiang.newai.memory;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ContextCompactorTest {

    @Test
    void keepsMessagesWithinBudget() {
        List<ChatMessage> messages = List.of(UserMessage.from("你好"), AiMessage.from("你好，有什么可以帮你？"));
        List<ChatMessage> compacted = ContextCompactor.compact(messages, 3000);
        assertEquals(2, compacted.size());
    }

    @Test
    void compactsLongHistoryIntoSummaryAndKeepsRecentMessages() {
        List<ChatMessage> messages = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            messages.add(UserMessage.from("第 " + i + " 轮问题：" + "很长的中文内容".repeat(20)));
            messages.add(AiMessage.from("第 " + i + " 轮回答：" + "详细说明内容".repeat(20)));
        }

        List<ChatMessage> compacted = ContextCompactor.compact(messages, 500);

        assertTrue(ContextCompactor.estimateTokens(compacted) <= 500, "压缩后应在 token 预算内");
        assertTrue(compacted.get(0) instanceof SystemMessage);
        assertTrue(((SystemMessage) compacted.get(0)).text().startsWith(ContextCompactor.SUMMARY_PREFIX));
        assertTrue(((SystemMessage) compacted.get(0)).text().contains("轮问题"));
        ChatMessage last = compacted.get(compacted.size() - 1);
        assertEquals("第 29 轮回答：" + "详细说明内容".repeat(20), ((AiMessage) last).text());
        assertEquals(1, compacted.stream().filter(m -> m instanceof SystemMessage).count());
    }

    @Test
    void mergesExistingSummaryWithoutDuplicatingPrefix() {
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(SystemMessage.from(ContextCompactor.SUMMARY_PREFIX + "用户之前讨论了 RAG 评测"));
        for (int i = 0; i < 12; i++) {
            messages.add(UserMessage.from("新问题 " + i + "：" + "补充说明".repeat(30)));
            messages.add(AiMessage.from("新回答 " + i + "：" + "详细回复".repeat(30)));
        }

        List<ChatMessage> first = ContextCompactor.compact(messages, 500);
        List<ChatMessage> second = ContextCompactor.compact(first, 500);

        long summaries = second.stream().filter(m -> m instanceof SystemMessage
                && ((SystemMessage) m).text().startsWith(ContextCompactor.SUMMARY_PREFIX)).count();
        assertEquals(1, summaries);
        assertTrue(((SystemMessage) second.get(0)).text().contains("用户之前讨论了 RAG 评测"));
    }
}
