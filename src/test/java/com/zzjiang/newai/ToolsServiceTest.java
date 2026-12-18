package com.zzjiang.newai;

import jakarta.annotation.Resource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertNotNull;

@SpringBootTest
class ToolsServiceTest {

    @Resource
    private AiService aiService;

    @Test
    void chatWithTools() {
        String question = "linux课程的章节标题？";
        String response = aiService.chatWithTools(question);
        assertNotNull(response);
        System.out.println("AI response: " + response);
    }

}