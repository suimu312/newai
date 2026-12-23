package com.zzjiang.newai.rag;

import com.zzjiang.newai.conversation.ConversationRepository;
import dev.langchain4j.rag.content.Content;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.Query;

import java.util.List;

/**
 * 用户级 RAG 检索器：
 * 通过 LangChain4j Query.metadata().chatMemoryId() 拿到当前会话 id，再反查会话所属用户，
 * 只在该用户的个人知识库中检索；游客会话返回空结果，避免跨用户泄露。
 */
public class UserScopedContentRetriever implements ContentRetriever {

    private final RagIndexService ragIndexService;
    private final ConversationRepository conversationRepository;

    public UserScopedContentRetriever(RagIndexService ragIndexService,
                                      ConversationRepository conversationRepository) {
        this.ragIndexService = ragIndexService;
        this.conversationRepository = conversationRepository;
    }

    @Override
    public List<Content> retrieve(Query query) {
        if (query == null || query.metadata() == null) {
            return List.of();
        }
        Object memoryId = query.metadata().chatMemoryId();
        if (!(memoryId instanceof Number number)) {
            return List.of();
        }
        Long userId = conversationRepository.findOwnerUserId(number.longValue());
        if (userId == null) {
            return List.of();
        }
        return ragIndexService.retrieve(userId, query.text());
    }
}
