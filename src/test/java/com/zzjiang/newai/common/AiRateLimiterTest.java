package com.zzjiang.newai.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AiRateLimiterTest {

    @Test
    void limitsConcurrencyAndReleases() {
        AiRateLimiter limiter = new AiRateLimiter();
        assertTrue(limiter.tryAcquire("USER:1"));
        assertTrue(limiter.tryAcquire("USER:1"));
        assertFalse(limiter.tryAcquire("USER:1"), "同一用户最多 2 路并发");
        limiter.release("USER:1");
        assertTrue(limiter.tryAcquire("USER:1"));
        assertTrue(limiter.tryAcquire("USER:2"), "不同用户互不影响");
    }
}
