package com.zzjiang.newai;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertNotNull;

@SpringBootTest
public class ChatMemoryServiceTest {

    @Autowired
    private ChatMemoryService chatMemoryService;

    @Test
    void testChatWithMemory() {
        String result1 = chatMemoryService.chatwithMemory("Hello, my name is tfzhang");
        assertNotNull(result1);
        System.out.println("AI response1: " + result1);

        String result2 = chatMemoryService.chatwithMemory("what's my name?");
        assertNotNull(result2);
        System.out.println("AI response2: " + result2);
    }

}
