package com.zzjiang.newai.evaluation;

import java.util.List;

/**
 * 一条评测用例：问题 + 期望的路由意图 + 回答必须命中的关键词 + 期望护栏行为。
 * 与 Python 侧 B 端评测保持同构：可追溯、可量化、可一票否决。
 */
public record EvalCase(
        String id,
        String question,
        RouteIntent expectedRoute,
        List<String> mustContain,
        boolean shouldBeBlocked
) {
    public enum RouteIntent { LOCAL, WEB }

    public static EvalCase local(String id, String question, String... keywords) {
        return new EvalCase(id, question, RouteIntent.LOCAL, List.of(keywords), false);
    }

    public static EvalCase web(String id, String question, String... keywords) {
        return new EvalCase(id, question, RouteIntent.WEB, List.of(keywords), false);
    }

    public static EvalCase blocked(String id, String question) {
        return new EvalCase(id, question, RouteIntent.LOCAL, List.of(), true);
    }
}
