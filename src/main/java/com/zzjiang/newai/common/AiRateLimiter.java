package com.zzjiang.newai.common;

import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 轻量 AI 请求资源控制（单实例内存版）：
 * - 每个用户/游客 60 秒内最多 20 次请求；
 * - 同一用户/游客最多同时 2 路 SSE 生成，防止并发刷爆模型额度。
 */
@Component
public class AiRateLimiter {

    private static final int MAX_REQUESTS_PER_MINUTE = 20;
    private static final int MAX_CONCURRENT = 2;
    private static final long WINDOW_MILLIS = 60_000L;

    private final Map<String, Deque<Long>> requestWindows = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> concurrent = new ConcurrentHashMap<>();

    public boolean tryAcquire(String ownerKey) {
        long now = System.currentTimeMillis();
        Deque<Long> window = requestWindows.computeIfAbsent(ownerKey, key -> new ArrayDeque<>());
        synchronized (window) {
            while (!window.isEmpty() && now - window.peekFirst() >= WINDOW_MILLIS) {
                window.pollFirst();
            }
            if (window.size() >= MAX_REQUESTS_PER_MINUTE) {
                return false;
            }
            AtomicInteger active = concurrent.computeIfAbsent(ownerKey, key -> new AtomicInteger());
            if (active.get() >= MAX_CONCURRENT) {
                return false;
            }
            window.addLast(now);
            active.incrementAndGet();
            return true;
        }
    }

    public void release(String ownerKey) {
        AtomicInteger active = concurrent.get(ownerKey);
        if (active != null) {
            active.updateAndGet(value -> Math.max(0, value - 1));
        }
    }
}
