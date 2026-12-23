package com.zzjiang.newai.conversation;

import com.zzjiang.newai.auth.JwtService;
import com.zzjiang.newai.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 多会话管理：每个登录用户/游客可拥有多个独立会话，所有读写都做归属校验。
 */
@Service
public class ConversationService {

    private static final int MAX_CONVERSATIONS_PER_OWNER = 50;
    private static final int TITLE_MAX_LENGTH = 24;

    private final ConversationRepository repository;

    public ConversationService(ConversationRepository repository) {
        this.repository = repository;
    }

    public List<ConversationView> list(JwtService.JwtPrincipal principal) {
        return repository.findByOwner(principal.ownerType(), principal.ownerKey()).stream()
                .map(ConversationView::from)
                .toList();
    }

    public ConversationView create(JwtService.JwtPrincipal principal, String title) {
        if (repository.countByOwner(principal.ownerType(), principal.ownerKey()) >= MAX_CONVERSATIONS_PER_OWNER) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "最多保留 " + MAX_CONVERSATIONS_PER_OWNER + " 个会话，请先删除旧会话");
        }
        String cleanTitle = title == null || title.isBlank() ? "新对话" : title.trim();
        if (cleanTitle.length() > 120) {
            cleanTitle = cleanTitle.substring(0, 120);
        }
        return ConversationView.from(repository.create(principal.ownerType(), principal.ownerKey(), cleanTitle));
    }

    public Conversation getOwned(JwtService.JwtPrincipal principal, long conversationId) {
        Conversation conversation = repository.findById(conversationId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "会话不存在"));
        if (!conversation.ownedBy(principal.ownerType(), principal.ownerKey())) {
            // 不暴露会话是否存在，统一返回 404，防止枚举他人会话
            throw new ApiException(HttpStatus.NOT_FOUND, "会话不存在");
        }
        return conversation;
    }

    public void delete(JwtService.JwtPrincipal principal, long conversationId) {
        getOwned(principal, conversationId);
        repository.deleteByIdAndOwner(conversationId, principal.ownerType(), principal.ownerKey());
    }

    public ConversationView rename(JwtService.JwtPrincipal principal, long conversationId, String title) {
        getOwned(principal, conversationId);
        String cleanTitle = title == null || title.isBlank() ? "新对话" : title.trim();
        if (cleanTitle.length() > 120) {
            cleanTitle = cleanTitle.substring(0, 120);
        }
        repository.updateTitleAndTouch(conversationId, cleanTitle);
        return repository.findById(conversationId).map(ConversationView::from)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "会话不存在"));
    }

    /**
     * 首条消息到达时用消息内容生成会话标题，并刷新 updated_at。
     */
    public Conversation touchForMessage(Conversation conversation, String message) {
        String title = conversation.title();
        if (title == null || title.isBlank() || "新对话".equals(title)) {
            String normalized = message.replaceAll("\\s+", " ").trim();
            title = normalized.length() > TITLE_MAX_LENGTH
                    ? normalized.substring(0, TITLE_MAX_LENGTH) + "…"
                    : normalized;
            if (title.isBlank()) {
                title = "新对话";
            }
            repository.updateTitleAndTouch(conversation.id(), title);
        } else {
            repository.touch(conversation.id());
        }
        return new Conversation(conversation.id(), conversation.ownerType(), conversation.ownerKey(), title,
                conversation.createdAt(), LocalDateTime.now());
    }

    public record ConversationView(long id, String title, LocalDateTime createdAt, LocalDateTime updatedAt) {
        public static ConversationView from(Conversation conversation) {
            return new ConversationView(conversation.id(), conversation.title(),
                    conversation.createdAt(), conversation.updatedAt());
        }
    }
}
