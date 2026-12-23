package com.zzjiang.newai.agent;

import com.zzjiang.newai.auth.AuthContext;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Agent 审计与确认接口：查看待确认操作、手动确认/拒绝、查询工具调用记录。
 */
@RestController
@RequestMapping("/api/agent")
public class AgentController {

    private final AgentActionService actionService;
    private final AgentAuditService auditService;

    public AgentController(AgentActionService actionService, AgentAuditService auditService) {
        this.actionService = actionService;
        this.auditService = auditService;
    }

    @GetMapping("/actions")
    public List<AgentAction> actions(HttpServletRequest request,
                                     @RequestParam(required = false) String status) {
        return actionService.list(AuthContext.requireUserId(request), status);
    }

    @PostMapping("/actions/{id}/confirm")
    public AgentAction confirm(HttpServletRequest request, @PathVariable String id) {
        return actionService.confirm(AuthContext.requireUserId(request), id);
    }

    @PostMapping("/actions/{id}/reject")
    public AgentAction reject(HttpServletRequest request, @PathVariable String id) {
        return actionService.reject(AuthContext.requireUserId(request), id);
    }

    @GetMapping("/logs")
    public Map<String, Object> logs(HttpServletRequest request,
                                    @RequestParam(defaultValue = "20") int limit) {
        long userId = AuthContext.requireUserId(request);
        return Map.of("logs", auditService.recent(userId, limit));
    }
}
