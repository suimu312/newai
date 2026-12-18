package com.zzjiang.newai;

import jakarta.annotation.Resource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 验收点测试
 */
@SpringBootTest
class AcceptanceTest {

    @Resource
    private AiService aiService;

    @Resource
    private WebSearchService webSearchService;

    /**
     * 验收点 1：普通对话
     */
    @Test
    void chat() {
        String result = aiService.chat("你好，介绍一下你自己");
        assertNotNull(result);
        assertFalse(result.isEmpty());
        System.out.println("普通对话：" + result);
    }

    /**
     * 验收点 2：本地 md 素材 RAG
     */
    @Test
    void chatWithRag() {
        String question = "Ubuntu系统下，有哪些常见的组合快捷键？";
        String result = aiService.chatWithRag(question);
        assertNotNull(result);
        assertFalse(result.isEmpty());
        System.out.println("RAG AI response: " + result);
    }

    /**
     * 验收点 3：工具调用，罗列 linux 课程章节标题
     */
    @Test
    void chatWithTools() {
        String result = aiService.chatWithTools("linux课程的章节标题？");
        assertNotNull(result);
        assertFalse(result.isEmpty());
        System.out.println("工具调用：" + result);
    }

    /**
     * 扩展：联网搜索
     */
    @Test
    void chatWithWebsearch() {
        String result = webSearchService.chat("请使用网络搜索关于最新的金价信息？");
        assertNotNull(result);
        assertFalse(result.isEmpty());
        System.out.println("联网搜索：" + result);
    }

}