package com.zzjiang.newai.controller;

import com.zzjiang.newai.AiService;
import com.zzjiang.newai.WebSearchService;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@CrossOrigin
@RestController
@RequestMapping("/api")
public class ChatController {

    @Resource
    private AiService aiService;

    @Resource
    private WebSearchService webSearchService;

    /**
     * 验收点 1：普通对话
     */
    @PostMapping("/chat")
    public Map<String, String> chat(@RequestBody Map<String, String> body) {
        String answer = aiService.chat(body.get("message"));
        return Map.of("answer", answer);
    }

    /**
     * 验收点 2：基于本地 md 素材的 RAG
     */
    @PostMapping("/rag")
    public Map<String, String> rag(@RequestBody Map<String, String> body) {
        String answer = aiService.chatWithRag(body.get("message"));
        return Map.of("answer", answer);
    }

    /**
     * 验收点 3：工具调用（罗列 Linux 课程章节标题）
     */
    @PostMapping("/tools")
    public Map<String, String> tools(@RequestBody Map<String, String> body) {
        String answer = aiService.chatWithTools(body.get("message"));
        return Map.of("answer", answer);
    }

    /**
     * 扩展：联网搜索
     */
    @PostMapping("/websearch")
    public Map<String, String> websearch(@RequestBody Map<String, String> body) {
        String answer = webSearchService.chat(body.get("message"));
        return Map.of("answer", answer);
    }

}