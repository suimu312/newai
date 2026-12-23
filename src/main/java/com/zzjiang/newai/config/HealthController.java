package com.zzjiang.newai.config;

import com.zzjiang.newai.common.AppMetrics;
import com.zzjiang.newai.memory.RedisCachedChatMemoryStore;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 健康检查与 Prometheus 指标端点（公开只读，不暴露任何用户数据）。
 */
@RestController
public class HealthController {

    private final JdbcTemplate jdbcTemplate;
    private final RedisCachedChatMemoryStore memoryStore;
    private final AppMetrics metrics;

    public HealthController(JdbcTemplate jdbcTemplate,
                            RedisCachedChatMemoryStore memoryStore,
                            AppMetrics metrics) {
        this.jdbcTemplate = jdbcTemplate;
        this.memoryStore = memoryStore;
        this.metrics = metrics;
    }

    @GetMapping("/api/health")
    public Map<String, Object> health() {
        boolean dbUp;
        String dbError = null;
        try {
            Integer one = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            dbUp = one != null && one == 1;
        } catch (Exception e) {
            dbUp = false;
            dbError = e.getMessage();
        }
        Map<String, Object> components = new LinkedHashMap<>();
        components.put("db", Map.of("status", dbUp ? "UP" : "DOWN"));
        Map<String, Object> redis = new LinkedHashMap<>();
        redis.put("circuit", memoryStore.circuitState().name());
        redis.put("available", memoryStore.isRedisAvailable());
        components.put("redis", redis);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", dbUp ? "UP" : "DOWN");
        result.put("timestamp", Instant.now().toString());
        result.put("components", components);
        if (dbError != null) {
            result.put("error", dbError);
        }
        return result;
    }

    @GetMapping(value = "/api/metrics", produces = "text/plain; version=0.0.4; charset=utf-8")
    public String metrics() {
        return metrics.prometheus();
    }
}
