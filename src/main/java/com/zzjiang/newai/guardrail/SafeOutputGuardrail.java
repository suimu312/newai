package com.zzjiang.newai.guardrail;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.guardrail.OutputGuardrail;
import dev.langchain4j.guardrail.OutputGuardrailResult;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * 输出护栏：拦截模型回复中可能泄露的个人敏感信息（PII）。
 * 命中手机号/身份证/邮箱则用重写结果脱敏返回，而不是直接阻断整个回答。
 */
@Component
public class SafeOutputGuardrail implements OutputGuardrail {

    private static final Pattern PHONE = Pattern.compile("1[3-9]\\d{9}");
    private static final Pattern ID_CARD = Pattern.compile("\\d{17}[0-9Xx]");
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.]+");

    @Override
    public OutputGuardrailResult validate(AiMessage aiMessage) {
        String text = aiMessage.text();
        if (text == null || text.isBlank()) {
            return success();
        }

        String redacted = PHONE.matcher(text).replaceAll("[手机号已脱敏]");
        redacted = ID_CARD.matcher(redacted).replaceAll("[身份证已脱敏]");
        redacted = EMAIL.matcher(redacted).replaceAll("[邮箱已脱敏]");

        // 发生了脱敏 → 用重写文本返回；否则原样通过（successWith 保留原文，便于调用方读取）
        return successWith(redacted);
    }
}
