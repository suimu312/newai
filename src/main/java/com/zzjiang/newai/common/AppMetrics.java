package com.zzjiang.newai.common;

import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/**
 * 轻量应用指标（不引入 Actuator/Prometheus 依赖，直接输出 Prometheus 文本格式）。
 * 采集 AI 请求量、错误量、限流量、活跃 SSE 连接数与耗时累计，供 /api/metrics 抓取。
 */
@Component
public class AppMetrics {

    private final LongAdder aiRequests = new LongAdder();
    private final LongAdder aiErrors = new LongAdder();
    private final LongAdder aiRateLimited = new LongAdder();
    private final LongAdder aiLatencyMsSum = new LongAdder();
    private final LongAdder aiLatencyCount = new LongAdder();
    private final AtomicLong activeAiStreams = new AtomicLong();

    public void onAiRequest() {
        aiRequests.increment();
    }

    public void onAiRateLimited() {
        aiRateLimited.increment();
    }

    public void onAiError() {
        aiErrors.increment();
    }

    public void onAiStreamStarted() {
        activeAiStreams.incrementAndGet();
    }

    public void onAiStreamFinished(long durationMs) {
        activeAiStreams.updateAndGet(value -> Math.max(0, value - 1));
        aiLatencyMsSum.add(Math.max(0, durationMs));
        aiLatencyCount.increment();
    }

    public String prometheus() {
        long requests = aiRequests.sum();
        long errors = aiErrors.sum();
        long limited = aiRateLimited.sum();
        long latencyCount = aiLatencyCount.sum();
        long latencySum = aiLatencyMsSum.sum();
        long active = activeAiStreams.get();
        StringBuilder sb = new StringBuilder();
        sb.append("# HELP newai_up 服务存活标记\n# TYPE newai_up gauge\nnewai_up 1\n");
        sb.append("# HELP newai_ai_requests_total AI 对话请求总数\n# TYPE newai_ai_requests_total counter\n")
                .append("newai_ai_requests_total ").append(requests).append('\n');
        sb.append("# HELP newai_ai_errors_total AI 对话错误总数\n# TYPE newai_ai_errors_total counter\n")
                .append("newai_ai_errors_total ").append(errors).append('\n');
        sb.append("# HELP newai_ai_rate_limited_total AI 请求被限流总数\n# TYPE newai_ai_rate_limited_total counter\n")
                .append("newai_ai_rate_limited_total ").append(limited).append('\n');
        sb.append("# HELP newai_ai_active_streams 当前活跃 SSE 流数量\n# TYPE newai_ai_active_streams gauge\n")
                .append("newai_ai_active_streams ").append(active).append('\n');
        sb.append("# HELP newai_ai_latency_ms_sum AI 流式请求耗时累计（毫秒）\n# TYPE newai_ai_latency_ms_sum counter\n")
                .append("newai_ai_latency_ms_sum ").append(latencySum).append('\n');
        sb.append("# HELP newai_ai_latency_ms_count AI 流式请求完成数量\n# TYPE newai_ai_latency_ms_count counter\n")
                .append("newai_ai_latency_ms_count ").append(latencyCount).append('\n');
        return sb.toString();
    }
}
