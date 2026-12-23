package com.zzjiang.newai.memory;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ChatMessageSerializer;
import dev.langchain4j.data.message.UserMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 缓存层单测：用 Mockito mock Redis，不依赖真实 Redis 服务。
 * 覆盖：缓存命中 / 未命中回源并回填 / Cache Aside 删除 / 三态熔断与 HALF_OPEN 恢复 / 失效重试 / 开关关闭。
 */
class RedisCachedChatMemoryStoreTest {

    private MySQLChatMemoryStore mysqlStore;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;

    private static final List<ChatMessage> MESSAGES = List.of(UserMessage.from("你好"));
    private static final String SERIALIZED = ChatMessageSerializer.messagesToJson(MESSAGES);

    @BeforeEach
    void setUp() {
        mysqlStore = mock(MySQLChatMemoryStore.class);
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
    }

    private RedisCachedChatMemoryStore store(boolean enabled) {
        return new RedisCachedChatMemoryStore(mysqlStore, redisTemplate, enabled, 1800L);
    }

    private RedisCachedChatMemoryStore storeWithCircuit(long openMillis, int threshold) {
        return new RedisCachedChatMemoryStore(mysqlStore, redisTemplate, true, 1800L, 3000, openMillis, threshold);
    }

    @Test
    @DisplayName("缓存命中：直接返回 Redis 数据，不查 MySQL")
    void cacheHit() {
        when(valueOps.get("newai:chat:u1")).thenReturn(SERIALIZED);

        List<ChatMessage> result = store(true).getMessages("u1");

        assertEquals(1, result.size());
        assertEquals("你好", ((UserMessage) result.get(0)).singleText());
        verify(mysqlStore, never()).getMessages(any());
        verify(valueOps, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("缓存未命中：回源 MySQL 并回填 Redis（带 TTL）")
    void cacheMissBackfill() {
        when(valueOps.get("newai:chat:u2")).thenReturn(null);
        when(mysqlStore.getMessages("u2")).thenReturn(MESSAGES);

        List<ChatMessage> result = store(true).getMessages("u2");

        assertEquals(1, result.size());
        verify(mysqlStore).getMessages("u2");
        verify(valueOps).set(eq("newai:chat:u2"), eq(SERIALIZED), eq(Duration.ofSeconds(1800)));
    }

    @Test
    @DisplayName("Cache Aside 写：先写 MySQL，再删除旧缓存（不覆盖写）")
    void updateDeletesCache() {
        store(true).updateMessages("u3", MESSAGES);

        InOrder inOrder = Mockito.inOrder(mysqlStore, redisTemplate);
        inOrder.verify(mysqlStore).updateMessages("u3", MESSAGES);
        inOrder.verify(redisTemplate).delete("newai:chat:u3");
        verify(valueOps, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    @DisplayName("三态熔断：连续失败达到阈值进入 OPEN，冷却后 HALF_OPEN 探测成功恢复 CLOSED")
    void circuitBreakerOpensAndRecoversThroughHalfOpen() throws Exception {
        when(valueOps.get("newai:chat:u4")).thenThrow(new RuntimeException("connection refused"));
        when(mysqlStore.getMessages(anyString())).thenReturn(MESSAGES);
        RedisCachedChatMemoryStore store = storeWithCircuit(60, 2);

        store.getMessages("u4");
        assertEquals(RedisCachedChatMemoryStore.CircuitState.CLOSED, store.circuitState());
        store.getMessages("u4");
        assertEquals(RedisCachedChatMemoryStore.CircuitState.OPEN, store.circuitState());
        assertFalse(store.isRedisAvailable());

        // OPEN 冷却期内不再访问 Redis
        store.getMessages("u5");
        verify(valueOps, times(2)).get(anyString());

        // 冷却结束，HALF_OPEN 探测成功恢复
        Thread.sleep(90);
        when(valueOps.get("newai:chat:u6")).thenReturn(SERIALIZED);
        List<ChatMessage> recovered = store.getMessages("u6");
        assertEquals(1, recovered.size());
        assertEquals(RedisCachedChatMemoryStore.CircuitState.CLOSED, store.circuitState());
        assertTrue(store.isRedisAvailable());
        verify(mysqlStore, never()).getMessages("u6");
    }

    @Test
    @DisplayName("HALF_OPEN 探测失败重新进入 OPEN，并在恢复后补删待失效缓存")
    void halfOpenProbeFailureReopensAndRetriesInvalidation() throws Exception {
        when(valueOps.get("newai:chat:u7")).thenThrow(new RuntimeException("down"));
        when(mysqlStore.getMessages(anyString())).thenReturn(MESSAGES);
        RedisCachedChatMemoryStore store = storeWithCircuit(50, 1);

        store.getMessages("u7");
        assertEquals(RedisCachedChatMemoryStore.CircuitState.OPEN, store.circuitState());

        // OPEN 期间写入：MySQL 成功，缓存删除进入待重试队列
        store.updateMessages("u7", MESSAGES);
        verify(mysqlStore).updateMessages("u7", MESSAGES);
        assertEquals(1, store.pendingInvalidationCount());

        // 冷却后探测仍失败 -> 重新 OPEN
        Thread.sleep(80);
        store.getMessages("u7");
        assertEquals(RedisCachedChatMemoryStore.CircuitState.OPEN, store.circuitState());

        // 再次冷却后探测成功 -> 自动补删 pending key
        Thread.sleep(80);
        when(valueOps.get("newai:chat:u8")).thenReturn(SERIALIZED);
        store.getMessages("u8");
        assertEquals(RedisCachedChatMemoryStore.CircuitState.CLOSED, store.circuitState());
        verify(redisTemplate, atLeastOnce()).delete("newai:chat:u7");
        assertEquals(0, store.pendingInvalidationCount());
    }

    @Test
    @DisplayName("开关关闭：完全不碰 Redis，纯 MySQL")
    void disabledFlagUsesMysqlOnly() {
        when(mysqlStore.getMessages("u9")).thenReturn(MESSAGES);

        List<ChatMessage> result = store(false).getMessages("u9");

        assertEquals(1, result.size());
        verify(mysqlStore).getMessages("u9");
        verifyNoInteractions(redisTemplate);
    }

    @Test
    @DisplayName("删除：MySQL 与 Redis 双清")
    void deleteBoth() {
        store(true).deleteMessages("u10");

        verify(mysqlStore).deleteMessages("u10");
        verify(redisTemplate).delete("newai:chat:u10");
    }
}
