package com.zzjiang.newai.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zzjiang.newai.memory.RedisCachedChatMemoryStore;
import com.zzjiang.newai.preference.UserPreferenceService;
import com.zzjiang.newai.rag.RagIndexService;
import com.zzjiang.newai.task.TaskService;
import dev.langchain4j.mcp.McpToolProvider;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.TokenStream;
import org.springframework.stereotype.Service;

/**
 * 为每次请求构建绑定 userId/conversationId 的任务 Agent：
 * 工具实例带当前用户身份，模型无法通过参数越权访问其他用户任务；同时保留 RAG、MCP、多轮记忆。
 */
@Service
public class TaskAgentService {

    private final StreamingChatModel streamingChatModel;
    private final RedisCachedChatMemoryStore chatMemoryStore;
    private final ContentRetriever contentRetriever;
    private final McpToolProvider mcpToolProvider;
    private final TaskService taskService;
    private final AgentActionService actionService;
    private final AgentAuditService auditService;
    private final RagIndexService ragIndexService;
    private final UserPreferenceService preferenceService;
    private final ObjectMapper objectMapper;

    public TaskAgentService(StreamingChatModel streamingChatModel,
                            RedisCachedChatMemoryStore chatMemoryStore,
                            ContentRetriever contentRetriever,
                            McpToolProvider mcpToolProvider,
                            TaskService taskService,
                            AgentActionService actionService,
                            AgentAuditService auditService,
                            RagIndexService ragIndexService,
                            UserPreferenceService preferenceService,
                            ObjectMapper objectMapper) {
        this.streamingChatModel = streamingChatModel;
        this.chatMemoryStore = chatMemoryStore;
        this.contentRetriever = contentRetriever;
        this.mcpToolProvider = mcpToolProvider;
        this.taskService = taskService;
        this.actionService = actionService;
        this.auditService = auditService;
        this.ragIndexService = ragIndexService;
        this.preferenceService = preferenceService;
        this.objectMapper = objectMapper;
    }

    public TokenStream chatStream(long userId, long conversationId, int memoryId,
                                  String message, String styleGuide, String language) {
        TaskAgentTools tools = new TaskAgentTools(userId, conversationId, taskService,
                actionService, auditService, ragIndexService, objectMapper);
        TaskAgentAssistant assistant = AiServices.builder(TaskAgentAssistant.class)
                .streamingChatModel(streamingChatModel)
                .chatMemoryProvider(id -> MessageWindowChatMemory.builder()
                        .id(id)
                        .maxMessages(60)
                        .chatMemoryStore(chatMemoryStore)
                        .build())
                .contentRetriever(contentRetriever)
                .tools(tools)
                .toolProvider(mcpToolProvider)
                .build();
        String preference = userId > 0
                ? preferenceService.promptAppendix(userId)
                : "当前为游客会话：不能调用任务写工具，也不能访问个人知识库；如用户要求操作任务，请先提示登录。";
        return assistant.chat(memoryId, message, styleGuide, language, preference);
    }
}
