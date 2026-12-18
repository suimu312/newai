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
 * 覆盖：缓存命中 / 未命中回源并回填 / Redis 异常熔断降级 / 开关关闭零侵入。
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
    @DisplayName("写穿透：先写 MySQL 再同步 Redis")
    void writeThrough() {
        store(true).updateMessages("u3", MESSAGES);

        InOrder inOrder = Mockito.inOrder(mysqlStore, valueOps);
        inOrder.verify(mysqlStore).updateMessages("u3", MESSAGES);
        inOrder.verify(valueOps).set(eq("newai:chat:u3"), eq(SERIALIZED), any(Duration.class));
    }

    @Test
    @DisplayName("Redis 读取异常：熔断降级到 MySQL，且后续不再尝试 Redis")
    void circuitBreakerOnReadFailure() {
        when(valueOps.get("newai:chat:u4")).thenThrow(new RuntimeException("connection refused"));
        when(mysqlStore.getMessages("u4")).thenReturn(MESSAGES);

        RedisCachedChatMemoryStore store = store(true);
        List<ChatMessage> result = store.getMessages("u4");

        assertEquals(1, result.size());
        verify(mysqlStore).getMessages("u4");
        assertFalse(store.isRedisAvailable(), "Redis 应已熔断");

        // 第二次读取：熔断器已开，不应再碰 Redis
        store.getMessages("u5");
        verify(valueOps, times(1)).get(anyString());
    }

    @Test
    @DisplayName("开关关闭：完全不碰 Redis，纯 MySQL")
    void disabledFlagUsesMysqlOnly() {
        when(mysqlStore.getMessages("u6")).thenReturn(MESSAGES);

        List<ChatMessage> result = store(false).getMessages("u6");

        assertEquals(1, result.size());
        verify(mysqlStore).getMessages("u6");
        verifyNoInteractions(redisTemplate);
    }

    @Test
    @DisplayName("删除：MySQL 与 Redis 双清")
    void deleteBoth() {
        store(true).deleteMessages("u7");

        verify(mysqlStore).deleteMessages("u7");
        verify(redisTemplate).delete("newai:chat:u7");
    }
}
