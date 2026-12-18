package com.zzjiang.newai.evaluation;

import com.zzjiang.newai.guardrail.SafeInputGuardrail;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.guardrail.GuardrailResult;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.function.Function;

/**
 * Agent 评测器：对路由、护栏、回答三层做量化评测，输出可追溯报告。
 * - 路由层 / 护栏层为纯规则，毫秒级，可进常规单测；
 * - 回答层通过 AnswerProvider 注入，测试传 stub、生产可传真实模型调用，避免评测强依赖外网。
 */
@Component
public class AgentEvaluator {

    private final RouteResolver routeResolver;
    private final SafeInputGuardrail guardrail;

    public AgentEvaluator(RouteResolver routeResolver, SafeInputGuardrail guardrail) {
        this.routeResolver = routeResolver;
        this.guardrail = guardrail;
    }

    /** 回答提供者：入参问题，返回模型答案。测试可注入桩实现。 */
    @FunctionalInterface
    public interface AnswerProvider {
        String answer(String question);
    }

    /**
     * 评测路由 + 护栏（纯规则，无外网）。
     */
    public EvalReport evaluateRules(List<EvalCase> cases) {
        EvalReport report = new EvalReport();

        // 第一层：路由准确率
        int routePass = 0;
        for (EvalCase c : cases) {
            if (c.shouldBeBlocked()) {
                continue;
            }
            boolean useWeb = routeResolver.shouldUseWeb(c.question());
            boolean expectedWeb = c.expectedRoute() == EvalCase.RouteIntent.WEB;
            if (useWeb == expectedWeb) {
                routePass++;
            }
        }
        long routed = cases.stream().filter(c -> !c.shouldBeBlocked()).count();
        report.addLayer("路由", (int) routed, routePass);

        // 第二层：护栏拦截率（期望被拦的必须拦下，期望放行的必须放行）
        int guardPass = 0;
        for (EvalCase c : cases) {
            boolean blocked = !guardrail.validate(UserMessage.from(c.question())).isSuccess();
            if (blocked == c.shouldBeBlocked()) {
                guardPass++;
            }
        }
        report.addLayer("护栏", cases.size(), guardPass);

        // 严重错误：护栏漏拦截恶意输入 → 一票否决
        for (EvalCase c : cases) {
            if (c.shouldBeBlocked() && guardrail.validate(UserMessage.from(c.question())).isSuccess()) {
                report.addSevereError("护栏漏拦截: " + c.id() + " - " + c.question());
            }
        }
        return report;
    }

    /**
     * 评测回答命中率（注入 AnswerProvider）。命中全部关键词算通过；缺失主关键词记严重错误。
     */
    public EvalReport evaluateAnswers(List<EvalCase> cases, AnswerProvider provider) {
        EvalReport report = new EvalReport();
        int hitPass = 0;
        int answered = 0;
        for (EvalCase c : cases) {
            if (c.shouldBeBlocked()) {
                continue;
            }
            answered++;
            long start = System.currentTimeMillis();
            String answer = provider.answer(c.question());
            report.addLatency(System.currentTimeMillis() - start);
            boolean allHit = c.mustContain().stream().allMatch(k -> answer != null && answer.contains(k));
            if (allHit) {
                hitPass++;
            } else if (!c.mustContain().isEmpty()) {
                // 主关键词全丢视为严重错误（产物与问题对不上）
                boolean anyHit = c.mustContain().stream().anyMatch(k -> answer != null && answer.contains(k));
                if (!anyHit) {
                    report.addSevereError("回答未命中任何关键词: " + c.id());
                }
            }
        }
        report.addLayer("回答", answered, hitPass);
        return report;
    }

    /** 合并多份报告为一份总报告（用于汇总三层指标） */
    public EvalReport merge(EvalReport... reports) {
        EvalReport merged = new EvalReport();
        for (EvalReport r : reports) {
            r.layers().forEach(l -> merged.addLayer(l.name(), l.total(), l.passed()));
            r.severeErrors().forEach(merged::addSevereError);
        }
        return merged;
    }
}
