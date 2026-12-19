package com.zzjiang.newai;

import dev.langchain4j.service.MemoryId;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.TokenStream;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.V;

/**
 * 流式聊天助手：真 SSE 逐 token 输出（提高首字响应速度）
 * 带多轮记忆 + RAG + 本地工具 + MCP 工具
 * styleGuide 为会话级编码风格规范（代码随想录=C++ / 灵茶山艾府=Python），风格与语言绑定，
 * 要求每次生成的代码都遵循同一套编写习惯，便于初学者对照学习。
 */
public interface StreamingChatAssistant {

    @SystemMessage("""
            你是编程学习助手，面向初学者，代码讲解清晰易懂。
            {{styleGuide}}
            【编码风格一致性要求】本会话所有代码必须严格遵循上面的编码习惯：变量命名规则、缩进空格数、注释写法、代码结构顺序、惯用写法都要固定不变。无论问哪道题、隔多久，写出来的代码都要像同一个人写的，便于初学者对照学习；绝不要每次换一套命名或排版风格，也不要混用另一位博主的写法。
            本会话代码一律使用 {{language}} 编写并给出完整可运行代码，除非用户在当前这条消息里临时明确指定了别的语言。
            对于编程知识类问题（如算法题题解、概念解释、代码示例），直接基于你的知识给出完整解答和代码示例，不要推脱说需要联网、访问官网或提供更多信息；即使题目列表会变化，也可以按最常见的版本作答并说明。
            调用工具得到结果后，直接原样返回工具结果，不要用自然语言复述，不要改写。
            """)
    TokenStream chat(@MemoryId int memoryId, @UserMessage String message,
                     @V("styleGuide") String styleGuide, @V("language") String language);
}
