package com.zzjiang.newai;

import com.zzjiang.newai.guardrail.SafeInputGuardrail;
import com.zzjiang.newai.guardrail.SafeOutputGuardrail;
import com.zzjiang.newai.memory.MySQLChatMemoryStore;
import com.zzjiang.newai.tools.ListMyChapters;
import dev.langchain4j.community.model.dashscope.QwenStreamingChatModel;
import dev.langchain4j.mcp.McpToolProvider;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.service.AiServices;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AiServiceFactory {
    @Resource
    private ChatModel qwchatModel;

    @Resource
    private ContentRetriever contentRetriever;

    @Resource
    private McpToolProvider mcpToolProvider;

    @Resource
    private MySQLChatMemoryStore mySQLChatMemoryStore;

    @Value("${langchain4j.community.dashscope.chat-model.api-key}")
    private String apiKey;

    @Value("${langchain4j.community.dashscope.chat-model.model-name}")
    private String modelName;

    /** 自建流式模型 Bean：starter 未自动注册 StreamingChatModel */
    @Bean
    public StreamingChatModel qwenStreamingChatModel() {
        return QwenStreamingChatModel.builder()
                .apiKey(apiKey)
                .modelName(modelName)
                .build();
    }

    /**
     * 主服务：对话 + RAG + 工具 + MCP
     */
    @Bean
    public AiService aiService() {
        return AiServices.builder(AiService.class)
                .chatModel(qwchatModel)
                .contentRetriever(contentRetriever)
                // 注册本地自定义工具
                .tools(new ListMyChapters())
                // 注册 MCP 工具提供者
                .toolProvider(mcpToolProvider)
                .build();
    }

    /**
     * 演示输入护栏的独立服务：护栏在调用模型前拦截敏感输入
     */
    @Bean
    public SafeChatService safeChatService() {
        return AiServices.builder(SafeChatService.class)
                .chatModel(qwchatModel)
                .inputGuardrailClasses(SafeInputGuardrail.class)
                .outputGuardrailClasses(SafeOutputGuardrail.class)
                .build();
    }

    /**
     * 聊天室本地助手：多轮记忆（按 memoryId 隔离）+ RAG + 本地工具 + MCP 工具，不联网
     * 联网请求由 WebSearchService 单独处理，见 AiChatStreamService 的路由
     */
    @Bean
    public ChatAssistant chatAssistant() {
        return AiServices.builder(ChatAssistant.class)
                .chatModel(qwchatModel)
                .chatMemoryProvider(memoryId -> MessageWindowChatMemory.builder()
                        .id(memoryId)
                        .maxMessages(20)
                        .chatMemoryStore(mySQLChatMemoryStore)
                        .build())
                .contentRetriever(contentRetriever)
                .tools(new ListMyChapters())
                .toolProvider(mcpToolProvider)
                .build();
    }

    /**
     * 流式聊天助手：与 chatAssistant 同能力（记忆/RAG/工具/MCP），但逐 token 输出
     */
    @Bean
    public StreamingChatAssistant streamingChatAssistant(StreamingChatModel qwenStreamingChatModel) {
        return AiServices.builder(StreamingChatAssistant.class)
                .streamingChatModel(qwenStreamingChatModel)
                .chatMemoryProvider(memoryId -> MessageWindowChatMemory.builder()
                        .id(memoryId)
                        .maxMessages(20)
                        .chatMemoryStore(mySQLChatMemoryStore)
                        .build())
                .contentRetriever(contentRetriever)
                .tools(new ListMyChapters())
                .toolProvider(mcpToolProvider)
                .build();
    }

}