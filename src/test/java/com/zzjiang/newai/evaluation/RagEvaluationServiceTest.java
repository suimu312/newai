package com.zzjiang.newai.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zzjiang.newai.guardrail.SafeInputGuardrail;
import com.zzjiang.newai.rag.RagIndexService;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.rag.content.Content;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RagEvaluationServiceTest {

    @Test
    void datasetHasHundredCasesWithExpectedDistribution() {
        RagEvaluationService service = new RagEvaluationService(new ObjectMapper(), new RouteResolver(),
                new SafeInputGuardrail(), mock(RagIndexService.class));
        Map<String, Object> summary = service.datasetSummary();

        assertEquals(100, summary.get("total"));
        @SuppressWarnings("unchecked")
        Map<String, Long> categories = (Map<String, Long>) summary.get("categories");
        assertEquals(40L, categories.get("fact"));
        assertEquals(15L, categories.get("multi_doc"));
        assertEquals(15L, categories.get("out_of_kb"));
        assertEquals(10L, categories.get("web_route"));
        assertEquals(10L, categories.get("tool"));
        assertEquals(10L, categories.get("guardrail"));
    }

    @Test
    void evaluatesRoutingGuardrailsAndRetrievalMetrics() {
        RagIndexService ragIndexService = mock(RagIndexService.class);
        List<RagEvaluationService.RagEvalCase> dataset = new RagEvaluationService(new ObjectMapper(), new RouteResolver(),
                new SafeInputGuardrail(), ragIndexService).loadDataset();
        // 对每个 fact/multi_doc 问题，返回包含其关键词的模拟检索结果；无关键词时返回空
        when(ragIndexService.retrieve(anyLong(), anyString(), anyInt())).thenAnswer(invocation -> {
            String question = invocation.getArgument(1);
            RagEvaluationService.RagEvalCase matched = dataset.stream()
                    .filter(c -> c.question().equals(question) && c.mustContain() != null && !c.mustContain().isEmpty())
                    .findFirst().orElse(null);
            if (matched == null) {
                return List.of();
            }
            return List.of(Content.from(TextSegment.from(String.join(" ", matched.mustContain()))));
        });

        RagEvaluationService service = new RagEvaluationService(new ObjectMapper(), new RouteResolver(),
                new SafeInputGuardrail(), ragIndexService);
        RagEvaluationService.RagEvalReport report = service.evaluate(1L, q -> q + " 任务", 5);

        assertEquals(100, report.totalCases());
        assertEquals(90, report.routeTotal(), "护栏拦截用例不参与路由评测");
        assertEquals(1.0, report.routeAccuracy(), 0.001);
        assertEquals(1.0, report.guardrailAccuracy(), 0.001);
        assertTrue(report.gatePassed());
        assertEquals(55, report.retrievalCases(), "40 fact + 15 multi_doc");
        assertEquals(1.0, report.recallAt5(), 0.001);
        assertEquals(1.0, report.mrr(), 0.001);
        assertEquals(65, report.answerCases(), "fact + multi_doc + tool 且 mustContain 非空");
        assertEquals(1.0, report.answerHitRate(), 0.001);

        Map<String, RagEvaluationService.RagEvalReport> compared = service.compareTopK(1L, 3, 5);
        assertTrue(compared.containsKey("topK=3"));
        assertTrue(compared.containsKey("topK=5"));
    }
}
