package com.zzjiang.newai.memory;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ChatMessageSerializer;
import dev.langchain4j.data.message.UserMessage;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Redis / MySQL 会话存储性能对比冒烟测试：
 * 使用 mock 存储模拟各场景（仅 MySQL、Redis 命中、未命中回源、Redis 故障降级、恢复），
 * 输出平均耗时与 P95，作为可重复执行的评测脚本；真实环境性能需结合真实 MySQL/Redis 压测。
 */
class RedisCachePerformanceTest {

    private static final int ITERATIONS = 120;
    private static final List<ChatMessage> MESSAGES = List.of(UserMessage.from("性能测试消息"));
    private static final String SERIALIZED = ChatMessageSerializer.messagesToJson(MESSAGES);

    @Test
    void compareScenariosAndPrintLatency() {
        MySQLChatMemoryStore mysql = mock(MySQLChatMemoryStore.class);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(mysql.getMessages(anyString())).thenAnswer(invocation -> {
            Thread.sleep(1);
            return MESSAGES;
        });
        when(ops.get(anyString())).thenAnswer(invocation -> {
            Thread.sleep(0, 200_000);
            return SERIALIZED;
        });

        RedisCachedChatMemoryStore mysqlOnly = new RedisCachedChatMemoryStore(mysql, redis, false, 1800L);
        List<Long> onlyMysql = measure(() -> mysqlOnly.getMessages("perf-mysql"));

        when(ops.get(anyString())).thenReturn(SERIALIZED);
        RedisCachedChatMemoryStore cached = new RedisCachedChatMemoryStore(mysql, redis, true, 1800L);
        List<Long> redisHit = measure(() -> cached.getMessages("perf-hit"));

        when(ops.get(anyString())).thenReturn(null);
        List<Long> redisMiss = measure(() -> cached.getMessages("perf-miss"));

        when(ops.get(anyString())).thenThrow(new RuntimeException("redis down"));
        List<Long> redisFailure = measure(() -> cached.getMessages("perf-fail"));

        System.out.printf("RedisCachePerformanceTest scenarios (iterations=%d):%n", ITERATIONS);
        print("mysql_only", onlyMysql);
        print("redis_hit", redisHit);
        print("redis_miss_backfill", redisMiss);
        print("redis_failure_degrade", redisFailure);

        assertEquals(ITERATIONS, onlyMysql.size());
        assertEquals(ITERATIONS, redisHit.size());
        assertEquals(ITERATIONS, redisMiss.size());
        assertEquals(ITERATIONS, redisFailure.size());
        assertTrue(avg(redisHit) <= avg(onlyMysql), "Redis 命中不应慢于每次回源 MySQL（mock 延迟下）");
    }

    private List<Long> measure(Runnable action) {
        List<Long> latencies = new ArrayList<>();
        for (int i = 0; i < ITERATIONS; i++) {
            long start = System.nanoTime();
            action.run();
            latencies.add((System.nanoTime() - start) / 1000L); // 微秒
        }
        return latencies;
    }

    private double avg(List<Long> values) {
        return values.stream().mapToLong(Long::longValue).average().orElse(0);
    }

    private long p95(List<Long> values) {
        List<Long> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int index = (int) Math.ceil(sorted.size() * 0.95) - 1;
        return sorted.get(Math.max(0, Math.min(sorted.size() - 1, index)));
    }

    private void print(String name, List<Long> values) {
        System.out.printf("  %-24s avg=%.1fus p95=%dus%n", name, avg(values), p95(values));
    }
}
