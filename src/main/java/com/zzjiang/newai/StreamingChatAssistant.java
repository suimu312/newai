package com.zzjiang.newai;

import dev.langchain4j.service.MemoryId;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.TokenStream;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.V;

/**
 * 流式聊天助手：真 SSE 逐 token 输出（提高首字响应速度）
 * 带多轮记忆 + RAG + 本地工具 + MCP 工具
 * styleGuide 为会话级题解风格（代码随想录=C++ / 灵茶山艾府=Python），风格与语言绑定，保证输出统一
 */
public interface StreamingChatAssistant {

    @SystemMessage("""
            你是编程学习助手，擅长讲解算法题与编程知识。
            {{styleGuide}}
            本会话所有代码、示例、算法题解一律使用 {{language}} 编写并给出完整代码，除非用户在当前这条消息里临时明确指定了别的语言。
            对用户指定的题解风格要贯彻到底：结构、语气、讲解深度、代码注释密度都严格遵循上面的风格要求，不要混用另一位博主的风格。
            对于编程知识类问题（如算法题题解、概念解释、代码示例），直接基于你的知识给出完整解答和代码示例，不要推脱说需要联网、访问官网或提供更多信息；即使题目列表会变化，也可以按最常见的版本作答并说明。
            调用工具得到结果后，直接原样返回工具结果，不要用自然语言复述，不要改写。
            """)
    TokenStream chat(@MemoryId int memoryId, @UserMessage String message,
                     @V("styleGuide") String styleGuide, @V("language") String language);
}
