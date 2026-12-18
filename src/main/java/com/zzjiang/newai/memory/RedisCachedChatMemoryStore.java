package com.zzjiang.newai.memory;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ChatMessageDeserializer;
import dev.langchain4j.data.message.ChatMessageSerializer;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 会话记忆缓存层：Redis 缓存 + MySQL 持久化的装饰器。
 *
 * <p>设计要点（工程化考点）：
 * <ul>
 *   <li><b>Cache-aside 读</b>：先查 Redis，命中直接返回；未命中回源 MySQL 并回填缓存。</li>
 *   <li><b>写穿透（write-through）</b>：先写 MySQL（主存储，保证不丢），成功后同步更新缓存。</li>
 *   <li><b>TTL 过期</b>：缓存带过期时间，避免脏数据长期驻留，也天然限制内存占用。</li>
 *   <li><b>熔断降级</b>：Redis 不可用时自动熔断，后续请求直接走 MySQL，项目不会因 Redis 挂掉而不可用。</li>
 *   <li><b>灰度开关</b>：{@code app.memory.redis-enabled} 默认 false，未部署 Redis 的环境零侵入。</li>
 * </ul>
 *
 * <p>本类实现 LangChain4j 的 {@link ChatMemoryStore} 接口，可无缝替换 MySQL store。
 */
@Slf4j
@Repository
public class RedisCachedChatMemoryStore implements ChatMemoryStore {

    private static final String KEY_PREFIX = "newai:chat:";

    private final MySQLChatMemoryStore mysqlStore;
    private final StringRedisTemplate redisTemplate;

    /** 灰度开关：false 时完全退化成纯 MySQL，不接触 Redis */
    private final boolean redisEnabled;

    /** 缓存 TTL（秒） */
    private final long ttlSeconds;

    /** 熔断标记：Redis 一旦异常就置 false，后续不再尝试，避免每次请求都等超时 */
    private final AtomicBoolean redisAvailable = new AtomicBoolean(true);

    public RedisCachedChatMemoryStore(
            MySQLChatMemoryStore mysqlStore,
            StringRedisTemplate redisTemplate,
            @Value("${app.memory.redis-enabled:false}") boolean redisEnabled,
            @Value("${app.memory.redis-ttl-seconds:1800}") long ttlSeconds) {
        this.mysqlStore = mysqlStore;
        this.redisTemplate = redisTemplate;
        this.redisEnabled = redisEnabled;
        this.ttlSeconds = ttlSeconds;
    }

    @Override
    public List<ChatMessage> getMessages(Object memoryId) {
        String key = key(memoryId);

        // 1) 读缓存：开关开启且未熔断时才尝试
        if (redisActive()) {
            try {
                String json = redisTemplate.opsForValue().get(key);
                if (json != null && !json.isBlank()) {
                    try {
                        return ChatMessageDeserializer.messagesFromJson(json);
                    } catch (Exception e) {
                        // 缓存数据坏了，当作未命中，回源重建
                        log.warn("会话缓存反序列化失败，回源 MySQL，memoryId={}: {}", memoryId, e.getMessage());
                    }
                }
            } catch (Exception e) {
                tripCircuit("读取", memoryId, e);
            }
        }

        // 2) 回源 MySQL（主存储，永远可信）
        List<ChatMessage> messages = mysqlStore.getMessages(memoryId);

        // 3) 回填缓存
        if (redisActive() && messages != null && !messages.isEmpty()) {
            try {
                redisTemplate.opsForValue().set(key, ChatMessageSerializer.messagesToJson(messages),
                        Duration.ofSeconds(ttlSeconds));
            } catch (Exception e) {
                tripCircuit("回填", memoryId, e);
            }
        }
        return messages;
    }

    @Override
    public void updateMessages(Object memoryId, List<ChatMessage> messages) {
        // 1) 先写 MySQL：主存储优先，保证持久化不丢
        mysqlStore.updateMessages(memoryId, messages);

        // 2) 再同步缓存（写穿透）
        if (redisActive()) {
            try {
                redisTemplate.opsForValue().set(key(memoryId), ChatMessageSerializer.messagesToJson(messages),
                        Duration.ofSeconds(ttlSeconds));
            } catch (Exception e) {
                tripCircuit("更新", memoryId, e);
            }
        }
    }

    @Override
    public void deleteMessages(Object memoryId) {
        // 两边都删，避免缓存残留导致"已删还能查到"
        mysqlStore.deleteMessages(memoryId);
        if (redisActive()) {
            try {
                redisTemplate.delete(key(memoryId));
            } catch (Exception e) {
                tripCircuit("删除", memoryId, e);
            }
        }
    }

    /** 开关开启且熔断器未跳闸时才碰 Redis */
    private boolean redisActive() {
        return redisEnabled && redisAvailable.get();
    }

    private String key(Object memoryId) {
        return KEY_PREFIX + memoryId;
    }

    /** 熔断：首次失败记一条 warn，后续静默降级 */
    private void tripCircuit(String op, Object memoryId, Exception e) {
        if (redisAvailable.compareAndSet(true, false)) {
            log.warn("Redis {}会话缓存失败，已熔断降级到 MySQL（后续请求不再尝试 Redis，项目继续可用）。" +
                    "memoryId={}, 原因={}", op, memoryId, e.getMessage());
        }
    }

    /** 供测试/监控观察熔断状态 */
    public boolean isRedisAvailable() {
        return redisAvailable.get();
    }
}
