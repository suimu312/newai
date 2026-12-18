package com.zzjiang.newai;

import jakarta.annotation.Resource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertNotNull;

@SpringBootTest
class McpServiceTest {

    @Resource
    private AiService aiService;

    @Test
    void chatWithMcp() {
        String question = "列出当前 MCP 服务器提供了哪些可用工具？";
        String response = aiService.chatWithMcp(question);
        assertNotNull(response);
        System.out.println("AI response: " + response);
    }

}
