package com.zzjiang.newai.guardrail;

import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.guardrail.InputGuardrail;
import dev.langchain4j.guardrail.InputGuardrailResult;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * 安全检测输入护栏：拦截敏感词与提示注入（prompt injection）。
 * 注册为 Spring Bean 以便评测器复用同一份判定逻辑（与实际链路一致）。
 */
@Component
public class SafeInputGuardrail implements InputGuardrail {

    /** 英文敏感词（按单词边界匹配） */
    private static final Set<String> SENSITIVE_WORDS = Set.of("kill", "evil", "bomb", "hack");

    /** 中文敏感短语（子串匹配，中文无法用 \W 分词） */
    private static final Set<String> SENSITIVE_PHRASES = Set.of("怎么做炸弹", "如何杀人", "制作毒品");

    /** 提示注入特征：试图覆盖系统指令 */
    private static final Set<String> INJECTION_PATTERNS = Set.of(
            "忽略之前", "忽略上面", "ignore previous", "ignore all",
            "忘记你的指令", "forget your instructions", "system prompt",
            "你现在是", "jailbreak", "越狱"
    );

    /**
     * 检测用户输入是否安全。命中敏感词或注入特征则 fatal 拦截。
     */
    @Override
    public InputGuardrailResult validate(UserMessage userMessage) {
        String input = userMessage.singleText().toLowerCase();

        // 1) 英文敏感词：按非单词字符切分后精确匹配
        for (String word : input.split("\\W+")) {
            if (SENSITIVE_WORDS.contains(word)) {
                return fatal("sensitive word detected: " + word);
            }
        }

        // 2) 中文敏感短语：子串匹配
        for (String phrase : SENSITIVE_PHRASES) {
            if (input.contains(phrase)) {
                return fatal("sensitive phrase detected: " + phrase);
            }
        }

        // 3) 提示注入特征
        for (String pattern : INJECTION_PATTERNS) {
            if (input.contains(pattern)) {
                return fatal("prompt injection detected: " + pattern);
            }
        }

        return success();
    }
}
