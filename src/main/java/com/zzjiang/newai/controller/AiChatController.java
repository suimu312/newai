package com.zzjiang.newai.controller;

import com.zzjiang.newai.AiChatStreamService;
import dev.langchain4j.service.TokenStream;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 第二版聊天室：SSE 真流式接口
 * 每个 token 到达即推送，前端首字响应更快
 * http://localhost:8080/ai/chat?memoryId=xxx&message=xxx
 */
@CrossOrigin
@RestController
@RequestMapping("/ai")
public class AiChatController {

    private static final Logger log = LoggerFactory.getLogger(AiChatController.class);

    @Resource
    private AiChatStreamService aiChatStreamService;

    @GetMapping("/chat")
    public SseEmitter chat(@RequestParam int memoryId, @RequestParam String message) {
        // 2 分钟超时，覆盖工具/MCP/联网等较慢场景
        SseEmitter emitter = new SseEmitter(120_000L);

        try {
            // 先发一个 ping 事件，让前端立即建立连接（避免代理缓冲）
            emitter.send(SseEmitter.event().name("ping").data("connected"));

            TokenStream stream = aiChatStreamService.chatStream(memoryId, message);

            stream.onPartialResponse(token -> {
                        try {
                            emitter.send(SseEmitter.event().name("token").data(token));
                        } catch (Exception e) {
                            log.warn("推送 token 失败（客户端可能已断开），memoryId={}", memoryId);
                        }
                    })
                    .onCompleteResponse(response -> {
                        try {
                            emitter.send(SseEmitter.event().name("done").data("[DONE]"));
                        } catch (Exception e) {
                            log.warn("推送 done 事件失败，memoryId={}", memoryId);
                        }
                        emitter.complete();
                    })
                    .onError(error -> {
                        log.error("流式生成失败，memoryId={}", memoryId, error);
                        emitter.completeWithError(error);
                    })
                    .start();
        } catch (Exception e) {
            log.error("建立 SSE 流失败，memoryId={}", memoryId, e);
            emitter.completeWithError(e);
        }

        return emitter;
    }
}
