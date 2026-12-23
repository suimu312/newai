package com.zzjiang.newai.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zzjiang.newai.AiChatStreamService;
import com.zzjiang.newai.auth.AuthContext;
import com.zzjiang.newai.auth.JwtService;
import com.zzjiang.newai.common.AiRateLimiter;
import com.zzjiang.newai.common.ApiException;
import com.zzjiang.newai.common.AppMetrics;
import com.zzjiang.newai.conversation.Conversation;
import com.zzjiang.newai.conversation.ConversationService;
import com.zzjiang.newai.guardrail.SafeInputGuardrail;
import com.zzjiang.newai.guardrail.StreamingRedactor;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.guardrail.InputGuardrailResult;
import dev.langchain4j.service.TokenStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 统一 AI 流式接口（POST + JSON Body，需 JWT，登录用户与游客都可用）：
 * - conversationId 必须属于当前用户/游客，服务端校验归属；memoryId 由会话 id 派生；
 * - 游客由服务端签发独立 guestId，不能访问任务与知识库；
 * - 输入护栏拦截敏感/注入内容；
 * - 流式输出先经过 StreamingRedactor 滑动缓冲脱敏，再推送给客户端，原始敏感信息不出服务端；
 * - 每用户/游客限流 20 次/分钟、最多 2 路并发。
 */
@Slf4j
@RestController
@RequestMapping("/api/ai")
public class AiApiController {

    private static final int MAX_MESSAGE_LENGTH = 4000;

    private final AiChatStreamService aiChatStreamService;
    private final SafeInputGuardrail safeInputGuardrail;
    private final ConversationService conversationService;
    private final AiRateLimiter rateLimiter;
    private final AppMetrics metrics;
    private final ObjectMapper objectMapper;

    public AiApiController(AiChatStreamService aiChatStreamService,
                           SafeInputGuardrail safeInputGuardrail,
                           ConversationService conversationService,
                           AiRateLimiter rateLimiter,
                           AppMetrics metrics,
                           ObjectMapper objectMapper) {
        this.aiChatStreamService = aiChatStreamService;
        this.safeInputGuardrail = safeInputGuardrail;
        this.conversationService = conversationService;
        this.rateLimiter = rateLimiter;
        this.metrics = metrics;
        this.objectMapper = objectMapper;
    }

    @PostMapping(value = "/chat", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.TEXT_EVENT_STREAM_VALUE + ";charset=UTF-8")
    public SseEmitter chat(HttpServletRequest request,
                           HttpServletResponse servletResponse,
                           @RequestBody ChatRequest body) {
        servletResponse.setCharacterEncoding("UTF-8");
        JwtService.JwtPrincipal principal = AuthContext.requirePrincipal(request);
        String text = body == null || body.message() == null ? "" : body.message().trim();
        if (text.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "消息不能为空");
        }
        if (text.length() > MAX_MESSAGE_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "消息过长，请控制在 " + MAX_MESSAGE_LENGTH + " 字以内");
        }

        Conversation conversation;
        if (body.conversationId() == null) {
            long createdId = conversationService.create(principal, null).id();
            conversation = conversationService.getOwned(principal, createdId);
        } else {
            conversation = conversationService.getOwned(principal, body.conversationId());
        }
        conversation = conversationService.touchForMessage(conversation, text);

        metrics.onAiRequest();
        String ownerKey = principal.ownerType() + ":" + principal.ownerKey();
        if (!rateLimiter.tryAcquire(ownerKey)) {
            metrics.onAiRateLimited();
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "请求过于频繁，请稍后再试（每分钟最多 20 次、同时最多 2 路生成）");
        }
        metrics.onAiStreamStarted();
        long streamStartedAt = System.currentTimeMillis();

        SseEmitter emitter = new SseEmitter(120_000L);
        AtomicBoolean closed = new AtomicBoolean(false);
        AtomicBoolean released = new AtomicBoolean(false);
        Runnable releaseOnce = () -> {
            if (released.compareAndSet(false, true)) {
                rateLimiter.release(ownerKey);
                metrics.onAiStreamFinished(System.currentTimeMillis() - streamStartedAt);
            }
        };
        emitter.onCompletion(releaseOnce);
        emitter.onTimeout(releaseOnce);
        emitter.onError(error -> releaseOnce.run());
        int memoryId = Math.toIntExact(conversation.id());

        try {
            sendEvent(emitter, closed, "ping", "connected");
            sendEvent(emitter, closed, "conversation",
                    objectMapper.writeValueAsString(Map.of("id", conversation.id(), "title", conversation.title())));

            InputGuardrailResult inputCheck = safeInputGuardrail.validate(UserMessage.from(text));
            if (!inputCheck.isSuccess()) {
                log.warn("输入护栏拦截，owner={}, reason={}", ownerKey, inputCheck.failures());
                sendToken(emitter, closed, "抱歉，该请求包含不安全内容，已被安全护栏拦截。");
                finish(emitter, closed, releaseOnce);
                return emitter;
            }

            TokenStream stream = aiChatStreamService.chatStream(memoryId, principal.userId(), conversation.id(), text);
            StreamingRedactor redactor = new StreamingRedactor();

            stream.onPartialResponse(token -> {
                        String safe = redactor.accept(token);
                        if (!safe.isEmpty()) {
                            sendToken(emitter, closed, safe);
                        }
                    })
                    .onCompleteResponse(response -> {
                        String tail = redactor.finish();
                        if (!tail.isEmpty()) {
                            sendToken(emitter, closed, tail);
                        }
                        finish(emitter, closed, releaseOnce);
                    })
                    .onError(error -> {
                        metrics.onAiError();
                        log.error("流式生成失败，owner={}", ownerKey, error);
                        String tail = redactor.finish();
                        if (!tail.isEmpty()) {
                            sendToken(emitter, closed, tail);
                        }
                        sendEvent(emitter, closed, "error", "AI 服务暂时不可用，请稍后重试");
                        finish(emitter, closed, releaseOnce);
                    })
                    .start();
        } catch (Exception e) {
            metrics.onAiError();
            log.error("建立 SSE 流失败，owner={}", ownerKey, e);
            sendEvent(emitter, closed, "error", "建立流式连接失败");
            finish(emitter, closed, releaseOnce);
        }
        return emitter;
    }

    private void sendToken(SseEmitter emitter, AtomicBoolean closed, String token) {
        try {
            sendEvent(emitter, closed, "token", objectMapper.writeValueAsString(token));
        } catch (Exception e) {
            sendEvent(emitter, closed, "error", "消息编码失败");
        }
    }

    private void sendEvent(SseEmitter emitter, AtomicBoolean closed, String event, String data) {
        if (closed.get()) {
            return;
        }
        try {
            // 以 UTF-8 字节发送，避免默认 StringHttpMessageConverter 使用 ISO-8859-1 导致中文乱码
            emitter.send(SseEmitter.event().name(event)
                    .data(data.getBytes(StandardCharsets.UTF_8), MediaType.TEXT_PLAIN));
        } catch (Exception e) {
            closed.set(true);
            log.debug("SSE 推送失败（客户端可能已断开），event={}: {}", event, e.getMessage());
        }
    }

    private void finish(SseEmitter emitter, AtomicBoolean closed, Runnable releaseOnce) {
        if (!closed.get()) {
            sendEvent(emitter, closed, "done", "[DONE]");
            if (!closed.get()) {
                try {
                    emitter.complete();
                } catch (Exception ignored) {
                    // 连接已结束
                }
            }
        }
        releaseOnce.run();
    }

    public record ChatRequest(Long conversationId, String message) {
    }
}
