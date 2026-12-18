package com.zzjiang.newai.controller;

import com.zzjiang.newai.AiChatStreamService;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 第二版聊天室：SSE 流式接口
 * 对应前端 http://localhost:8080/ai/chat?memoryId=xxx&message=xxx
 */
@CrossOrigin
@RestController
@RequestMapping("/ai")
public class AiChatController {

    @Resource
    private AiChatStreamService aiChatStreamService;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    @GetMapping("/chat")
    public SseEmitter chat(@RequestParam int memoryId, @RequestParam String message) {
        SseEmitter emitter = new SseEmitter(120_000L);

        executor.execute(() -> {
            try {
                String answer = aiChatStreamService.chat(memoryId, message);
                emitter.send(SseEmitter.event().data(answer));
                emitter.complete();
            } catch (Exception e) {
                emitter.completeWithError(e);
            }
        });

        return emitter;
    }
}
