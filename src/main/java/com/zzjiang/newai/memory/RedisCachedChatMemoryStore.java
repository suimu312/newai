package com.zzjiang.newai.memory;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ChatMessageDeserializer;
import dev.langchain4j.data.message.ChatMessageSerializer;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 会话记忆缓存层：Redis 缓存 + MySQL 持久化的装饰器。
 *
 * <p>设计要点：
 * <ul>
 *   <li><b>Cache Aside</b>：读先 Redis，未命中回源 MySQL 并回填；写先 MySQL，成功后删除缓存而不是覆盖写，避免并发旧值回填。</li>
 *   <li><b>同会话并发写控制</b>：同一 memoryId 的读/写/删按 key 加锁，避免同会话并发写入互相覆盖缓存。</li>
 *   <li><b>三态熔断</b>：CLOSED -> 连续失败达到阈值 -> OPEN；冷却 openMillis 后进入 HALF_OPEN 放行一次探测，
 *       探测成功恢复 CLOSED，失败重新 OPEN。</li>
 *   <li><b>失效重试</b>：Redis 故障期间待删除的 key 进入 pendingInvalidations，恢复后自动补删，保证缓存一致性。</li>
 *   <li><b>上下文压缩</b>：写入前按 token 预算裁剪并生成历史摘要，避免 20 条短消息 / 长消息预算失衡。</li>
 * </ul>
 */
@Slf4j
@Repository
public class RedisCachedChatMemoryStore implements ChatMemoryStore {

    private static final String KEY_PREFIX = "newai:chat:";
    private static final int DEFAULT_CONTEXT_MAX_TOKENS = 3000;
    private static final long DEFAULT_OPEN_MILLIS = 30_000L;
    private static final int DEFAULT_FAILURE_THRESHOLD = 3;

    public enum CircuitState {
        CLOSED, OPEN, HALF_OPEN
    }

    private final MySQLChatMemoryStore mysqlStore;
    private final StringRedisTemplate redisTemplate;
    private final boolean redisEnabled;
    private final long ttlSeconds;
    private final int contextMaxTokens;
    private final long openMillis;
    private final int failureThreshold;

    private final AtomicReference<CircuitState> circuit = new AtomicReference<>(CircuitState.CLOSED);
    private final AtomicInteger consecutiveFailures = new AtomicInteger(0);
    private final AtomicLong openedAt = new AtomicLong(0);
    private final AtomicBoolean halfOpenProbeInFlight = new AtomicBoolean(false);
    private final AtomicBoolean retryingInvalidations = new AtomicBoolean(false);
    private final Set<String> pendingInvalidations = ConcurrentHashMap.newKeySet();
    private final Map<String, Object> keyLocks = new ConcurrentHashMap<>();

    @Autowired
    public RedisCachedChatMemoryStore(
            MySQLChatMemoryStore mysqlStore,
            StringRedisTemplate redisTemplate,
            @Value("${app.memory.redis-enabled:false}") boolean redisEnabled,
            @Value("${app.memory.redis-ttl-seconds:1800}") long ttlSeconds) {
        this(mysqlStore, redisTemplate, redisEnabled, ttlSeconds, DEFAULT_CONTEXT_MAX_TOKENS,
                DEFAULT_OPEN_MILLIS, DEFAULT_FAILURE_THRESHOLD);
    }

    /**
     * 测试/调优用构造器：可自定义上下文预算、熔断冷却时间与失败阈值。
     */
    public RedisCachedChatMemoryStore(
            MySQLChatMemoryStore mysqlStore,
            StringRedisTemplate redisTemplate,
            boolean redisEnabled,
            long ttlSeconds,
            int contextMaxTokens,
            long openMillis,
            int failureThreshold) {
        this.mysqlStore = mysqlStore;
        this.redisTemplate = redisTemplate;
        this.redisEnabled = redisEnabled;
        this.ttlSeconds = ttlSeconds;
        this.contextMaxTokens = contextMaxTokens;
        this.openMillis = openMillis;
        this.failureThreshold = Math.max(1, failureThreshold);
    }

    @Override
    public List<ChatMessage> getMessages(Object memoryId) {
        String key = key(memoryId);
        synchronized (lockFor(key)) {
            // 1) Cache Aside 读
            boolean redisFailedThisRead = false;
            if (tryEnterRedis()) {
                try {
                    String json = redisTemplate.opsForValue().get(key);
                    onRedisSuccess();
                    if (json != null && !json.isBlank()) {
                        try {
                            return ChatMessageDeserializer.messagesFromJson(json);
                        } catch (Exception e) {
                            log.warn("会话缓存反序列化失败，回源 MySQL，memoryId={}: {}", memoryId, e.getMessage());
                        }
                    }
                } catch (Exception e) {
                    redisFailedThisRead = true;
                    onRedisFailure("读取", memoryId, e);
                }
            }

            // 2) 回源 MySQL 并做上下文预算压缩
            List<ChatMessage> messages = ContextCompactor.compact(mysqlStore.getMessages(memoryId), contextMaxTokens);

            // 3) 回填缓存（本次读未失败、且熔断器允许访问 Redis）
            if (!redisFailedThisRead && messages != null && !messages.isEmpty() && tryEnterRedis()) {
                try {
                    redisTemplate.opsForValue().set(key, ChatMessageSerializer.messagesToJson(messages),
                            Duration.ofSeconds(ttlSeconds));
                    onRedisSuccess();
                } catch (Exception e) {
                    onRedisFailure("回填", memoryId, e);
                }
            }
            return messages;
        }
    }

    @Override
    public void updateMessages(Object memoryId, List<ChatMessage> messages) {
        String key = key(memoryId);
        synchronized (lockFor(key)) {
            List<ChatMessage> compacted = ContextCompactor.compact(messages, contextMaxTokens);
            // 1) 先写 MySQL（主存储）
            mysqlStore.updateMessages(memoryId, compacted);
            // 2) Cache Aside：删除旧缓存，避免并发读回填的旧值覆盖新数据
            invalidateCache(key, memoryId);
        }
    }

    @Override
    public void deleteMessages(Object memoryId) {
        String key = key(memoryId);
        synchronized (lockFor(key)) {
            mysqlStore.deleteMessages(memoryId);
            invalidateCache(key, memoryId);
        }
    }

    private void invalidateCache(String key, Object memoryId) {
        pendingInvalidations.add(key);
        if (tryEnterRedis()) {
            try {
                redisTemplate.delete(key);
                pendingInvalidations.remove(key);
                onRedisSuccess();
            } catch (Exception e) {
                onRedisFailure("删除", memoryId, e);
            }
        }
    }

    /**
     * 尝试进入 Redis 访问：
     * - CLOSED：直接放行；
     * - OPEN：冷却未到拒绝，冷却到期 CAS 到 HALF_OPEN 并放行一次探测；
     * - HALF_OPEN：仅允许一个探测请求。
     */
    private boolean tryEnterRedis() {
        if (!redisEnabled) {
            return false;
        }
        CircuitState state = circuit.get();
        if (state == CircuitState.CLOSED) {
            return true;
        }
        if (state == CircuitState.OPEN) {
            if (System.currentTimeMillis() - openedAt.get() >= openMillis
                    && circuit.compareAndSet(CircuitState.OPEN, CircuitState.HALF_OPEN)) {
                halfOpenProbeInFlight.set(true);
                log.info("Redis 缓存熔断冷却结束，进入 HALF_OPEN 探测");
                return true;
            }
            return false;
        }
        return halfOpenProbeInFlight.compareAndSet(false, true);
    }

    private void onRedisSuccess() {
        CircuitState previous = circuit.getAndSet(CircuitState.CLOSED);
        consecutiveFailures.set(0);
        halfOpenProbeInFlight.set(false);
        if (previous != CircuitState.CLOSED) {
            log.info("Redis 缓存探测成功，熔断器恢复 CLOSED");
        }
        retryPendingInvalidations();
    }

    private void onRedisFailure(String op, Object memoryId, Exception e) {
        halfOpenProbeInFlight.set(false);
        int failures = consecutiveFailures.incrementAndGet();
        CircuitState previous = circuit.get();
        if (previous == CircuitState.HALF_OPEN || failures >= failureThreshold) {
            if (circuit.getAndSet(CircuitState.OPEN) != CircuitState.OPEN) {
                openedAt.set(System.currentTimeMillis());
                log.warn("Redis {}会话缓存失败（连续 {} 次），熔断 OPEN，{} ms 后进入 HALF_OPEN 探测。" +
                        "memoryId={}, 原因={}", op, failures, openMillis, memoryId, e.getMessage());
            }
        }
    }

    private void retryPendingInvalidations() {
        if (pendingInvalidations.isEmpty() || !retryingInvalidations.compareAndSet(false, true)) {
            return;
        }
        try {
            for (String pendingKey : List.copyOf(pendingInvalidations)) {
                try {
                    redisTemplate.delete(pendingKey);
                    pendingInvalidations.remove(pendingKey);
                    log.info("Redis 恢复后补删缓存成功: {}", pendingKey);
                } catch (Exception e) {
                    log.debug("补删缓存失败，保留待重试: {}", pendingKey);
                    return;
                }
            }
        } finally {
            retryingInvalidations.set(false);
        }
    }

    private Object lockFor(String key) {
        return keyLocks.computeIfAbsent(key, k -> new Object());
    }

    private String key(Object memoryId) {
        return KEY_PREFIX + memoryId;
    }

    public boolean isRedisAvailable() {
        return redisEnabled && circuit.get() == CircuitState.CLOSED;
    }

    public CircuitState circuitState() {
        return circuit.get();
    }

    public int pendingInvalidationCount() {
        return pendingInvalidations.size();
    }

    public int consecutiveFailures() {
        return consecutiveFailures.get();
    }
}
