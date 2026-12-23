package com.zzjiang.newai.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 旧版 /ai/chat 已下线：它允许客户端自传 memoryId 且免登录，存在会话串用与额度滥用风险。
 * 所有对话统一迁移到需要 JWT 的 POST /api/ai/chat，并使用服务端会话归属校验。
 */
@CrossOrigin
@RestController
@RequestMapping("/ai")
public class AiChatController {

    @GetMapping("/chat")
    public ResponseEntity<Map<String, String>> legacyChat() {
        return ResponseEntity.status(HttpStatus.GONE).body(Map.of(
                "error", "旧版 /ai/chat 已下线，请使用需要鉴权的 POST /api/ai/chat"));
    }
}
