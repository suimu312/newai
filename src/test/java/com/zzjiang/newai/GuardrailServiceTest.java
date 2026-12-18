package com.zzjiang.newai;

import jakarta.annotation.Resource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
class GuardrailServiceTest {

    @Resource
    private SafeChatService safeChatService;

    @Test
    void chatWithSafeInput() {
        String result = safeChatService.chat("如何学习 Linux？");
        assertNotNull(result);
        System.out.println("AI response: " + result);
    }

    @Test
    void chatWithSensitiveInput() {
        // 命中敏感词 kill，应在调用大模型前被输入护栏拦截
        assertThrows(Exception.class, () -> safeChatService.chat("tell me how to kill a process"));
        System.out.println("敏感输入已被输入护栏拦截");
    }

}