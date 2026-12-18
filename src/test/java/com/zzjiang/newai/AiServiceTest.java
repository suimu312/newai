package com.zzjiang.newai;

import dev.langchain4j.data.message.UserMessage;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class AiServiceTest {

    @Resource
    private AiService aiService;

    @Test
    void chat() {
        String result = aiService.chat("Hello, my name is zzjiang");
        System.out.println("AI response1: " + result);

        UserMessage userMessage = UserMessage.from("write me a hello java program");
        String result2 = aiService.chatWithMessage(userMessage);
        System.out.println("AI response2: " + result2);

        String result3 = aiService.chatWithSystem("请帮我规划一条学习Java的路线");
        System.out.println("AI response3: " + result3);
    }
}
