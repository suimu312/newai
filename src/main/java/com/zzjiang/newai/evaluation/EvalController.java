package com.zzjiang.newai.evaluation;

import com.zzjiang.newai.auth.AuthContext;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 评测接口（需登录）：
 * - GET /api/eval/rag/dataset 查看评测集规模与分类；
 * - POST /api/eval/rag/run?topK=5 运行规则 + 检索评测（依赖当前用户知识库，会调用 Embedding）；
 * - POST /api/eval/rag/compare 对比 topK=3 与 topK=5。
 */
@RestController
@RequestMapping("/api/eval/rag")
public class EvalController {

    private final RagEvaluationService evaluationService;

    public EvalController(RagEvaluationService evaluationService) {
        this.evaluationService = evaluationService;
    }

    @GetMapping("/dataset")
    public Map<String, Object> dataset(HttpServletRequest request) {
        AuthContext.requireUserId(request);
        return evaluationService.datasetSummary();
    }

    @PostMapping("/run")
    public RagEvaluationService.RagEvalReport run(HttpServletRequest request,
                                                  @RequestParam(defaultValue = "5") int topK) {
        long userId = AuthContext.requireUserId(request);
        return evaluationService.evaluate(userId, null, Math.max(1, Math.min(topK, 20)));
    }

    @PostMapping("/compare")
    public Map<String, RagEvaluationService.RagEvalReport> compare(HttpServletRequest request) {
        long userId = AuthContext.requireUserId(request);
        return evaluationService.compareTopK(userId, 3, 5);
    }
}
