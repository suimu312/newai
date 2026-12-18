package com.zzjiang.newai;

import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.UserMessage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertNotNull;




@SpringBootTest
public class AIchatTest {

    @Autowired
    private AIchat aiChat;

    @Test
    void testChat() {
        String prompt = "Hello, how are you?";
        String response = aiChat.chat(prompt);
        assertNotNull(response);
        System.out.println("AI response: " + response);
    }

    @Test
    void testChatWithMessage() {
        UserMessage userMessage = UserMessage.from(
                TextContent.from("描述图片"),
                ImageContent.from("https://66bond.com/tuchuang/default-cover.jpg")
        );
        aiChat.chatWithMessage(userMessage);
    }
    @Test
    void testChatWithSystem() {
        String message = "请帮我规划一条学习Java的路线";
        String response = aiChat.chatWithSystem(message);
        assertNotNull(response);
        System.out.println("AI response: " + response);
    }


}





