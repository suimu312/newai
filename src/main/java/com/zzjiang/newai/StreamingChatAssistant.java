package com.zzjiang.newai;

import dev.langchain4j.service.MemoryId;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.TokenStream;
import dev.langchain4j.service.UserMessage;

/**
 * 流式聊天助手：真 SSE 逐 token 输出（提高首字响应速度）
 * 带多轮记忆 + RAG + 本地工具 + MCP 工具
 */
public interface StreamingChatAssistant {

    @SystemMessage("你是编程学习助手。调用工具得到结果后，直接原样返回工具结果，不要用自然语言复述，不要改写。")
    TokenStream chat(@MemoryId int memoryId, @UserMessage String message);
}
