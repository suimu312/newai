package com.zzjiang.newai;

import dev.langchain4j.service.MemoryId;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.UserMessage;

/**
 * 聊天室助手：带多轮记忆 + RAG + 本地工具 + MCP 工具
 */
public interface ChatAssistant {

    @SystemMessage("你是编程学习助手。调用工具得到结果后，直接原样返回工具结果，不要用自然语言复述，不要改写。")
    String chat(@MemoryId int memoryId, @UserMessage String message);
}
