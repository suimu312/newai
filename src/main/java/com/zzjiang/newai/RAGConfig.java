package com.zzjiang.newai;

import com.zzjiang.newai.conversation.ConversationRepository;
import com.zzjiang.newai.rag.RagIndexService;
import com.zzjiang.newai.rag.UserScopedContentRetriever;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * RAG 配置：使用用户级 ContentRetriever，按会话所属用户隔离知识库检索。
 * 向量索引的加载、增量写入与落盘由 RagIndexService 管理。
 */
@Configuration
public class RAGConfig {

    @Bean
    public ContentRetriever contentRetriever(RagIndexService ragIndexService,
                                             ConversationRepository conversationRepository) {
        return new UserScopedContentRetriever(ragIndexService, conversationRepository);
    }
}
