package com.zzjiang.newai;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 聊天室服务：先按问题内容路由，再走对应助手。
 * 命中联网类关键词 -> WebSearchService（联网搜索）
 * 否则 -> ChatAssistant（本地 RAG + 工具 + MCP，不联网）
 */
@Service
@Slf4j
public class AiChatStreamService {

    @Resource
    private ChatAssistant chatAssistant;

    @Resource
    private WebSearchService webSearchService;

    /** 命中这些词就走联网搜索 */
    private static final List<String> WEB_KEYWORDS = List.of(
            "联网", "上网", "网上", "网络搜索", "网页", "新闻", "天气",
            "股价", "金价", "黄金", "汇率", "最新", "实时", "资讯",
            "热点", "热搜", "比分", "赛程", "行情", "百度", "谷歌",
            "搜索一下", "网络工具"
    );

    public String chat(int memoryId, String message) {
        boolean useWeb = WEB_KEYWORDS.stream().anyMatch(message::contains);

        String answer;
        if (useWeb) {
            log.info("路由=联网搜索，memoryId={}", memoryId);
            answer = webSearchService.chat(message);
        } else {
            log.info("路由=本地RAG/工具，memoryId={}", memoryId);
            answer = chatAssistant.chat(memoryId, message);
        }
        log.info("AI response: {}", answer);
        return answer;
    }
}
