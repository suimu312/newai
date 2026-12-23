package com.zzjiang.newai.memory;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;

import java.util.ArrayList;
import java.util.List;

/**
 * 上下文预算压缩器：
 * - 用轻量 token 估算（中文按 1 字 1 token，英文/符号按 4 字符 1 token）控制历史长度；
 * - 超预算时保留最近消息，把更早的消息压缩成一条【历史对话摘要】系统消息；
 * - 摘要随聊天记忆一起持久化，下一轮继续合并，避免早期关键信息完全丢失。
 */
public final class ContextCompactor {

    public static final String SUMMARY_PREFIX = "【历史对话摘要】";
    private static final int MAX_SUMMARY_CHARS = 1200;
    private static final int MAX_SNIPPET_CHARS = 120;

    private ContextCompactor() {
    }

    public static List<ChatMessage> compact(List<ChatMessage> messages, int maxTokens) {
        if (messages == null || messages.isEmpty()) {
            return messages == null ? List.of() : messages;
        }
        int budget = Math.max(300, maxTokens);

        String existingSummary = "";
        List<ChatMessage> rest = new ArrayList<>();
        for (ChatMessage message : messages) {
            if (message instanceof SystemMessage system && system.text() != null
                    && system.text().startsWith(SUMMARY_PREFIX)) {
                existingSummary = system.text().substring(SUMMARY_PREFIX.length()).trim();
            } else {
                rest.add(message);
            }
        }

        int summaryLimit = Math.max(60, Math.min(MAX_SUMMARY_CHARS, budget / 2));
        if (existingSummary.length() > summaryLimit) {
            existingSummary = existingSummary.substring(0, summaryLimit);
        }
        int summaryTokens = estimateTextTokens(SUMMARY_PREFIX + existingSummary);
        int totalTokens = summaryTokens;
        for (ChatMessage message : rest) {
            totalTokens += estimateMessageTokens(message);
        }
        if (totalTokens <= budget) {
            if (existingSummary.isBlank()) {
                return new ArrayList<>(rest);
            }
            List<ChatMessage> result = new ArrayList<>();
            result.add(SystemMessage.from(SUMMARY_PREFIX + existingSummary));
            result.addAll(rest);
            return result;
        }

        int available = Math.max(80, budget - summaryLimit - estimateTextTokens(SUMMARY_PREFIX) - 20);
        List<ChatMessage> keptReversed = new ArrayList<>();
        List<ChatMessage> removed = new ArrayList<>();
        int used = 0;
        for (int i = rest.size() - 1; i >= 0; i--) {
            ChatMessage message = rest.get(i);
            int tokens = estimateMessageTokens(message);
            boolean mustKeepLast = keptReversed.isEmpty();
            if (mustKeepLast || used + tokens <= available) {
                keptReversed.add(message);
                used += tokens;
            } else {
                removed.add(0, message);
            }
        }

        String mergedSummary = mergeSummary(existingSummary, removed, summaryLimit);
        List<ChatMessage> result = new ArrayList<>();
        if (!mergedSummary.isBlank()) {
            result.add(SystemMessage.from(SUMMARY_PREFIX + mergedSummary));
        }
        for (int i = keptReversed.size() - 1; i >= 0; i--) {
            result.add(keptReversed.get(i));
        }
        return result;
    }

    public static int estimateTokens(List<ChatMessage> messages) {
        if (messages == null) {
            return 0;
        }
        int total = 0;
        for (ChatMessage message : messages) {
            total += estimateMessageTokens(message);
        }
        return total;
    }

    private static int estimateMessageTokens(ChatMessage message) {
        return 4 + estimateTextTokens(messageText(message));
    }

    public static String messageText(ChatMessage message) {
        if (message == null) {
            return "";
        }
        if (message instanceof UserMessage user) {
            return user.hasSingleText() ? user.singleText() : user.contents().toString();
        }
        if (message instanceof AiMessage ai) {
            return ai.text() == null ? "" : ai.text();
        }
        if (message instanceof SystemMessage system) {
            return system.text() == null ? "" : system.text();
        }
        if (message instanceof ToolExecutionResultMessage tool) {
            return tool.text() == null ? "" : tool.text();
        }
        return message.toString();
    }

    private static int estimateTextTokens(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int cjk = 0;
        int other = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 0x4E00 && c <= 0x9FFF || c >= 0x3000 && c <= 0x303F || c >= 0xFF00 && c <= 0xFFEF) {
                cjk++;
            } else {
                other++;
            }
        }
        return cjk + (int) Math.ceil(other / 4.0);
    }

    private static String mergeSummary(String existing, List<ChatMessage> removed, int maxChars) {
        StringBuilder sb = new StringBuilder();
        if (existing != null && !existing.isBlank()) {
            sb.append(existing.trim());
        }
        for (ChatMessage message : removed) {
            if (sb.length() >= maxChars) {
                break;
            }
            String text = messageText(message).replaceAll("\\s+", " ").trim();
            if (text.isEmpty()) {
                continue;
            }
            String role;
            if (message instanceof UserMessage) {
                role = "用户";
            } else if (message instanceof AiMessage) {
                role = "助手";
            } else if (message instanceof ToolExecutionResultMessage) {
                role = "工具";
            } else {
                role = "系统";
            }
            String snippet = text.length() > MAX_SNIPPET_CHARS ? text.substring(0, MAX_SNIPPET_CHARS) + "…" : text;
            if (sb.length() > 0) {
                sb.append("；");
            }
            sb.append(role).append("：").append(snippet);
        }
        String merged = sb.toString();
        if (merged.length() > maxChars) {
            merged = merged.substring(0, Math.max(0, maxChars - 1)) + "…";
        }
        return merged;
    }
}
