package com.zzjiang.newai.evaluation;

import java.util.ArrayList;
import java.util.List;

/**
 * 评测报告：三层指标（路由/护栏/回答）+ 严重错误一票否决。
 * 门控逻辑与 Python 侧 B 端一致：任一严重错误存在 → 整体不通过，不参与平均分。
 */
public class EvalReport {

    public record Layer(String name, int total, int passed, double passRate) {}

    private final List<Layer> layers = new ArrayList<>();
    private final List<String> severeErrors = new ArrayList<>();
    private long totalLatencyMs;

    public void addLayer(String name, int total, int passed) {
        double rate = total == 0 ? 0.0 : (double) passed / total;
        layers.add(new Layer(name, total, passed, rate));
    }

    public void addSevereError(String error) {
        severeErrors.add(error);
    }

    public void addLatency(long ms) {
        totalLatencyMs += ms;
    }

    public List<Layer> layers() {
        return List.copyOf(layers);
    }

    public List<String> severeErrors() {
        return List.copyOf(severeErrors);
    }

    public boolean isGatePassed() {
        return severeErrors.isEmpty();
    }

    /** 北极星分：各层通过率的均值；存在严重错误时为 0（一票否决） */
    public double northStar() {
        if (!isGatePassed() || layers.isEmpty()) {
            return 0.0;
        }
        return layers.stream().mapToDouble(Layer::passRate).average().orElse(0.0);
    }

    public long avgLatencyMs(int sampleCount) {
        return sampleCount == 0 ? 0 : totalLatencyMs / sampleCount;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append("===== Agent 评测报告 =====\n");
        for (Layer l : layers) {
            sb.append(String.format("  %-8s %d/%d  (%.0f%%)%n", l.name(), l.passed(), l.total(), l.passRate() * 100));
        }
        sb.append(String.format("  北极星分: %.3f%n", northStar()));
        sb.append(String.format("  门控: %s%n", isGatePassed() ? "通过" : "一票否决"));
        if (!severeErrors.isEmpty()) {
            sb.append("  严重错误:\n");
            severeErrors.forEach(e -> sb.append("    - ").append(e).append("\n"));
        }
        return sb.toString();
    }
}
