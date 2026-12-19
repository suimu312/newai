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

    @SystemMessage("""
            你是编程学习助手。
            对于编程知识类问题（如算法题题解、概念解释、代码示例），直接基于你的知识给出完整解答和代码示例，不要推脱说需要联网、访问官网或提供更多信息；即使题目列表会变化，也可以按最常见的版本作答并说明。
            调用工具得到结果后，直接原样返回工具结果，不要用自然语言复述，不要改写。
            """)
    TokenStream chat(@MemoryId int memoryId, @UserMessage String message);
}
