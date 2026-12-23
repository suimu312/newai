package com.zzjiang.newai;

import com.zzjiang.newai.agent.TaskAgentService;
import com.zzjiang.newai.evaluation.RouteResolver;
import dev.langchain4j.service.TokenStream;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 聊天室服务：先按问题内容路由，再走对应助手。
 * 命中联网类关键词 -> WebSearchService（联网搜索）
 * 否则 -> ChatAssistant（本地 RAG + 工具 + MCP，不联网）
 *
 * 题解风格由 SolutionStylePreferenceStore 按会话管理，风格与语言绑定：
 * 代码随想录=C++，灵茶山艾府=Python，保证同一会话输出风格统一。
 */
@Service
@Slf4j
public class AiChatStreamService {

    @Resource
    private ChatAssistant chatAssistant;

    @Resource
    private WebSearchService webSearchService;

    @Resource
    private StreamingChatAssistant streamingChatAssistant;

    @Resource
    private RouteResolver routeResolver;

    @Resource
    private SolutionStylePreferenceStore stylePreferenceStore;

    @Resource
    private TaskAgentService taskAgentService;

    public String chat(int memoryId, String message) {
        SolutionStylePreferenceStore.Resolution style = stylePreferenceStore.resolve(memoryId, message);
        boolean useWeb = routeResolver.shouldUseWeb(message);

        String answer;
        if (useWeb) {
            log.info("路由=联网搜索，memoryId={}", memoryId);
            answer = webSearchService.chat(message);
        } else {
            log.info("路由=本地RAG/工具，memoryId={}, 风格={}, 语言={}", memoryId, style.styleName(), style.language());
            answer = chatAssistant.chat(memoryId, message, style.guide(), style.language());
        }
        log.info("AI response: {}", answer);
        return answer;
    }

    /**
     * 真流式：返回 LangChain4j TokenStream，由调用方注册逐 token 回调后 start()。
     * 与 chat() 使用相同的路由判断，保留同步版本供测试/兼容使用。
     */
    public TokenStream chatStream(int memoryId, String message) {
        SolutionStylePreferenceStore.Resolution style = stylePreferenceStore.resolve(memoryId, message);
        boolean useWeb = routeResolver.shouldUseWeb(message);
        if (useWeb) {
            log.info("[stream] 路由=联网搜索，memoryId={}", memoryId);
            return webSearchService.chatStream(message);
        }
        log.info("[stream] 路由=本地RAG/工具，memoryId={}, 风格={}, 语言={}", memoryId, style.styleName(), style.language());
        return streamingChatAssistant.chat(memoryId, message, style.guide(), style.language());
    }

    /**
     * 工作台统一流式入口：本地路由走绑定当前用户/会话的任务 Agent（任务工具 + 个人知识库 + MCP + 记忆）。
     */
    public TokenStream chatStream(int memoryId, long userId, long conversationId, String message) {
        SolutionStylePreferenceStore.Resolution style = stylePreferenceStore.resolve(memoryId, message);
        boolean useWeb = routeResolver.shouldUseWeb(message);
        if (useWeb) {
            log.info("[stream] 路由=联网搜索，memoryId={}, userId={}", memoryId, userId);
            return webSearchService.chatStream(message);
        }
        log.info("[stream] 路由=任务Agent/本地RAG，memoryId={}, userId={}, 风格={}, 语言={}",
                memoryId, userId, style.styleName(), style.language());
        return taskAgentService.chatStream(userId, conversationId, memoryId, message, style.guide(), style.language());
    }
}
