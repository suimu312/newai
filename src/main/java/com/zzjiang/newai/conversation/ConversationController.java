package com.zzjiang.newai.conversation;

import com.zzjiang.newai.auth.AuthContext;
import com.zzjiang.newai.auth.JwtService;
import com.zzjiang.newai.conversation.ConversationService.ConversationView;
import com.zzjiang.newai.memory.RedisCachedChatMemoryStore;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

/**
 * 多会话接口：登录用户与游客令牌都可访问，但只能操作自己名下的会话。
 */
@RestController
@RequestMapping("/api/conversations")
public class ConversationController {

    private final ConversationService conversationService;
    private final RedisCachedChatMemoryStore chatMemoryStore;

    public ConversationController(ConversationService conversationService,
                                  RedisCachedChatMemoryStore chatMemoryStore) {
        this.conversationService = conversationService;
        this.chatMemoryStore = chatMemoryStore;
    }

    @GetMapping
    public List<ConversationView> list(HttpServletRequest request) {
        JwtService.JwtPrincipal principal = AuthContext.requirePrincipal(request);
        return conversationService.list(principal);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ConversationView create(HttpServletRequest request, @RequestBody(required = false) CreateRequest body) {
        JwtService.JwtPrincipal principal = AuthContext.requirePrincipal(request);
        return conversationService.create(principal, body == null ? null : body.title());
    }

    @PatchMapping("/{id}")
    public ConversationView rename(HttpServletRequest request, @PathVariable long id,
                                   @RequestBody RenameRequest body) {
        JwtService.JwtPrincipal principal = AuthContext.requirePrincipal(request);
        return conversationService.rename(principal, id, body == null ? null : body.title());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(HttpServletRequest request, @PathVariable long id) {
        JwtService.JwtPrincipal principal = AuthContext.requirePrincipal(request);
        conversationService.delete(principal, id);
    }

    /**
     * 查询会话历史消息：先校验会话归属，再按会话 id 读取聊天记忆（已包含 token 预算压缩后的摘要）。
     */
    @GetMapping("/{id}/messages")
    public List<MessageView> messages(HttpServletRequest request, @PathVariable long id) {
        JwtService.JwtPrincipal principal = AuthContext.requirePrincipal(request);
        conversationService.getOwned(principal, id);
        List<ChatMessage> history = chatMemoryStore.getMessages((int) id);
        List<MessageView> result = new ArrayList<>();
        if (history != null) {
            for (ChatMessage message : history) {
                String role = null;
                String text = null;
                if (message instanceof UserMessage user) {
                    role = "user";
                    text = user.hasSingleText() ? user.singleText() : user.contents().toString();
                } else if (message instanceof AiMessage ai) {
                    role = "assistant";
                    text = ai.text();
                } else if (message instanceof SystemMessage system) {
                    role = "system";
                    text = system.text();
                } else if (message instanceof ToolExecutionResultMessage tool) {
                    role = "tool";
                    text = tool.text();
                }
                if (role != null && text != null && !text.isBlank()) {
                    result.add(new MessageView(role, text));
                }
            }
        }
        if (result.size() > 100) {
            return result.subList(result.size() - 100, result.size());
        }
        return result;
    }

    public record MessageView(String role, String text) {
    }

    public record CreateRequest(String title) {
    }

    public record RenameRequest(String title) {
    }
}
