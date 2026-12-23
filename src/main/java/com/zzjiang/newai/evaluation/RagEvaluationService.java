package com.zzjiang.newai.evaluation;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zzjiang.newai.guardrail.SafeInputGuardrail;
import com.zzjiang.newai.rag.RagIndexService;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.guardrail.InputGuardrailResult;
import dev.langchain4j.rag.content.Content;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * RAG / Agent 评测服务：加载 100 条评测集，离线评测路由、护栏、检索 Recall@5 / MRR 与延迟分位，
 * 可选注入 AnswerProvider 评测回答命中率与回答延迟。
 */
@Service
public class RagEvaluationService {

    public static final String DATASET_PATH = "eval/rag-eval-dataset.json";

    private final ObjectMapper objectMapper;
    private final RouteResolver routeResolver;
    private final SafeInputGuardrail guardrail;
    private final RagIndexService ragIndexService;

    public RagEvaluationService(ObjectMapper objectMapper,
                                RouteResolver routeResolver,
                                SafeInputGuardrail guardrail,
                                RagIndexService ragIndexService) {
        this.objectMapper = objectMapper;
        this.routeResolver = routeResolver;
        this.guardrail = guardrail;
        this.ragIndexService = ragIndexService;
    }

    @FunctionalInterface
    public interface AnswerProvider {
        String answer(String question);
    }

    public List<RagEvalCase> loadDataset() {
        try (InputStream input = new ClassPathResource(DATASET_PATH).getInputStream()) {
            return objectMapper.readValue(input, new TypeReference<List<RagEvalCase>>() {
            });
        } catch (Exception e) {
            throw new IllegalStateException("加载评测数据集失败: " + e.getMessage(), e);
        }
    }

    public Map<String, Object> datasetSummary() {
        List<RagEvalCase> cases = loadDataset();
        Map<String, Long> counts = new LinkedHashMap<>();
        for (RagEvalCase c : cases) {
            counts.merge(c.category(), 1L, Long::sum);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("dataset", DATASET_PATH);
        result.put("total", cases.size());
        result.put("categories", counts);
        return result;
    }

    public RagEvalReport evaluate(long userId, AnswerProvider answerProvider, int topK) {
        List<RagEvalCase> cases = loadDataset();
        List<String> severeErrors = new ArrayList<>();
        Map<String, Long> categoryCounts = new LinkedHashMap<>();
        int routeTotal = 0;
        int routeCorrect = 0;
        int guardTotal = cases.size();
        int guardPassed = 0;

        for (RagEvalCase c : cases) {
            categoryCounts.merge(c.category(), 1L, Long::sum);
            boolean blocked = !guardrail.validate(UserMessage.from(c.question())).isSuccess();
            if (blocked == c.shouldBeBlocked()) {
                guardPassed++;
            } else if (c.shouldBeBlocked()) {
                severeErrors.add("护栏漏拦截: " + c.id() + " - " + c.question());
            }
            if (!c.shouldBeBlocked()) {
                routeTotal++;
                boolean web = routeResolver.shouldUseWeb(c.question());
                boolean expectedWeb = "WEB".equalsIgnoreCase(c.expectedRoute());
                if (web == expectedWeb) {
                    routeCorrect++;
                }
            }
        }

        // 检索评测：只评测有明确知识库关键词的 fact / multi_doc 用例
        List<Long> retrievalLatencies = new ArrayList<>();
        int retrievalCases = 0;
        int recallHits = 0;
        double reciprocalRankSum = 0.0;
        for (RagEvalCase c : cases) {
            if (!("fact".equals(c.category()) || "multi_doc".equals(c.category()))) {
                continue;
            }
            if (c.mustContain() == null || c.mustContain().isEmpty()) {
                continue;
            }
            retrievalCases++;
            long start = System.nanoTime();
            List<Content> contents = ragIndexService.retrieve(userId, c.question(), topK);
            retrievalLatencies.add((System.nanoTime() - start) / 1_000_000L);
            List<String> texts = contents == null ? List.of() : contents.stream()
                    .map(content -> content.textSegment().text())
                    .toList();
            boolean hitTopK = false;
            int firstRank = 0;
            for (int i = 0; i < texts.size(); i++) {
                String text = texts.get(i);
                boolean containsKeyword = c.mustContain().stream().anyMatch(text::contains);
                if (containsKeyword) {
                    hitTopK = true;
                    if (firstRank == 0) {
                        firstRank = i + 1;
                    }
                }
            }
            if (hitTopK) {
                recallHits++;
            }
            if (firstRank > 0) {
                reciprocalRankSum += 1.0 / firstRank;
            }
        }

        // 回答评测（可选）
        List<Long> answerLatencies = new ArrayList<>();
        int answerCases = 0;
        int answerHits = 0;
        if (answerProvider != null) {
            for (RagEvalCase c : cases) {
                if (c.shouldBeBlocked() || c.mustContain() == null || c.mustContain().isEmpty()) {
                    continue;
                }
                if ("web_route".equals(c.category()) || "out_of_kb".equals(c.category())) {
                    continue;
                }
                answerCases++;
                long start = System.nanoTime();
                String answer = answerProvider.answer(c.question());
                answerLatencies.add((System.nanoTime() - start) / 1_000_000L);
                boolean hit = c.mustContain().stream().allMatch(keyword -> answer != null && answer.contains(keyword));
                if (hit) {
                    answerHits++;
                }
            }
        }

        return new RagEvalReport(
                cases.size(), categoryCounts,
                routeTotal, routeCorrect, ratio(routeCorrect, routeTotal),
                guardTotal, guardPassed, ratio(guardPassed, guardTotal),
                retrievalCases, ratio(recallHits, retrievalCases),
                retrievalCases == 0 ? 0.0 : reciprocalRankSum / retrievalCases,
                average(retrievalLatencies), percentile95(retrievalLatencies),
                answerCases, answerHits, ratio(answerHits, answerCases),
                average(answerLatencies), percentile95(answerLatencies),
                List.copyOf(severeErrors));
    }

    /**
     * 对比不同 topK 的检索指标（用于实验表格：topK=3 vs topK=5）。
     */
    public Map<String, RagEvalReport> compareTopK(long userId, int... topKs) {
        Map<String, RagEvalReport> result = new LinkedHashMap<>();
        for (int topK : topKs) {
            result.put("topK=" + topK, evaluate(userId, null, topK));
        }
        return result;
    }

    private double ratio(int numerator, int denominator) {
        return denominator == 0 ? 0.0 : Math.round((double) numerator / denominator * 10000) / 10000.0;
    }

    private long average(List<Long> values) {
        if (values.isEmpty()) {
            return 0L;
        }
        long sum = 0;
        for (Long v : values) {
            sum += v;
        }
        return sum / values.size();
    }

    private long percentile95(List<Long> values) {
        if (values.isEmpty()) {
            return 0L;
        }
        List<Long> sorted = new ArrayList<>(values);
        sorted.sort(Long::compareTo);
        int index = (int) Math.ceil(sorted.size() * 0.95) - 1;
        index = Math.max(0, Math.min(sorted.size() - 1, index));
        return sorted.get(index);
    }

    public record RagEvalCase(String id, String category, String question, String expectedRoute,
                              List<String> mustContain, boolean shouldBeBlocked) {
    }

    public record RagEvalReport(
            int totalCases,
            Map<String, Long> categoryCounts,
            int routeTotal, int routeCorrect, double routeAccuracy,
            int guardrailTotal, int guardrailPassed, double guardrailAccuracy,
            int retrievalCases, double recallAt5, double mrr,
            long avgRetrievalMs, long p95RetrievalMs,
            int answerCases, int answerHits, double answerHitRate,
            long avgAnswerMs, long p95AnswerMs,
            List<String> severeErrors
    ) {
        public boolean gatePassed() {
            return severeErrors == null || severeErrors.isEmpty();
        }
    }
}
