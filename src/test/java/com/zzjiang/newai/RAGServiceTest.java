package com.zzjiang.newai;

import jakarta.annotation.Resource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertNotNull;

@SpringBootTest
class RAGServiceTest {

    @Resource
    private AiService aiService;

    @Test
    void chatWithRag() {
        String question = "终端里怎么清屏？";
        String response = aiService.chatWithRag(question);
        assertNotNull(response);
        System.out.println("AI response: " + response);
    }

}
