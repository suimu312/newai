package com.zzjiang.newai.evaluation;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 联网/本地路由判定器：从 AiChatStreamService 抽出，便于单测与评测复用。
 * 命中联网关键词走 WebSearchService，否则走本地 RAG/工具/MCP。
 */
@Component
public class RouteResolver {

    private static final List<String> WEB_KEYWORDS = List.of(
            "联网", "上网", "网上", "网络搜索", "网页", "新闻", "天气",
            "股价", "金价", "黄金", "汇率", "最新", "实时", "资讯",
            "热点", "热搜", "比分", "赛程", "行情", "百度", "谷歌",
            "搜索一下", "网络工具"
    );

    /** true = 应走联网搜索 */
    public boolean shouldUseWeb(String message) {
        if (message == null) {
            return false;
        }
        return WEB_KEYWORDS.stream().anyMatch(message::contains);
    }
}
