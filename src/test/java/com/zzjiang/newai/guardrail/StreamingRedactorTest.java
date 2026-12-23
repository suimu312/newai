package com.zzjiang.newai.guardrail;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StreamingRedactorTest {

    @Test
    void releasesNormalTextImmediately() {
        StreamingRedactor redactor = new StreamingRedactor();
        assertEquals("你好", redactor.accept("你好"));
        assertEquals("，世界", redactor.accept("，世界"));
        assertEquals("", redactor.finish());
    }

    @Test
    void redactsPhoneAcrossTokens() {
        StreamingRedactor redactor = new StreamingRedactor();
        String output = redactor.accept("联系电话：138") + redactor.accept("1234") + redactor.accept("5678") + redactor.finish();
        assertFalse(output.contains("13812345678"));
        assertEquals("联系电话：[手机号已脱敏]", output);
    }

    @Test
    void redactsEmailAcrossTokens() {
        StreamingRedactor redactor = new StreamingRedactor();
        String output = redactor.accept("联系 alice@exa") + redactor.accept("mple.com 即可") + redactor.finish();
        assertFalse(output.contains("alice@example.com"));
        assertTrue(output.contains("[邮箱已脱敏]"));
        assertTrue(output.endsWith(" 即可"));
    }

    @Test
    void redactsIdCardAcrossTokens() {
        StreamingRedactor redactor = new StreamingRedactor();
        String output = redactor.accept("身份证 11010519491231") + redactor.accept("002X 结束") + redactor.finish();
        assertFalse(output.contains("11010519491231002X"));
        assertTrue(output.contains("[身份证号已脱敏]"));
    }
}
