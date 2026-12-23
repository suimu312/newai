package com.zzjiang.newai.guardrail;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 流式输出增量脱敏器：
 * - 在 token 真正推送到 SSE 之前做滑动缓冲，只释放已经确定安全的文本；
 * - 对可能跨越多个 token 的手机号 / 邮箱 / 身份证号，保留未确定尾部直到可以判断；
 * - 不会把原始敏感信息发送到客户端，也就不需要“先发送、后 replace”的补救方案。
 */
public class StreamingRedactor {

    private static final Pattern ID_CARD = Pattern.compile("(?<!\\d)\\d{17}[\\dXx](?!\\d)");
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)1[3-9]\\d{9}(?!\\d)");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern TRAILING_EMAIL_CANDIDATE = Pattern.compile("[A-Za-z0-9._%+-]{1,64}@?[A-Za-z0-9.-]*$");
    private static final Pattern TRAILING_DIGITS = Pattern.compile("\\d{1,18}$");
    private static final int MAX_EMAIL_HOLD = 64;

    private final StringBuilder pending = new StringBuilder();

    public String accept(String token) {
        if (token == null || token.isEmpty()) {
            return "";
        }
        pending.append(token);
        int cut = safeCut(pending);
        if (cut <= 0) {
            return "";
        }
        String safe = pending.substring(0, cut);
        pending.delete(0, cut);
        return redact(safe);
    }

    public String finish() {
        String rest = redact(pending.toString());
        pending.setLength(0);
        return rest;
    }

    /**
     * 计算当前缓冲中可以安全释放的前缀长度：末尾可能是敏感信息开头的部分继续留在缓冲区。
     */
    private int safeCut(CharSequence buffer) {
        int length = buffer.length();
        int cut = length;

        // 末尾连续数字最多可能是手机号 / 身份证号的一部分，先扣住
        Matcher digits = TRAILING_DIGITS.matcher(buffer);
        if (digits.find()) {
            cut = Math.min(cut, digits.start());
        }

        // 末尾英文/符号串可能是邮箱的一部分（例如 user@example 跨 token 到达）
        Matcher emailCandidate = TRAILING_EMAIL_CANDIDATE.matcher(buffer);
        if (emailCandidate.find()) {
            int start = emailCandidate.start();
            if (buffer.length() - start <= MAX_EMAIL_HOLD) {
                cut = Math.min(cut, start);
            }
        }
        return Math.max(0, cut);
    }

    public static String redact(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String result = ID_CARD.matcher(text).replaceAll("[身份证号已脱敏]");
        result = PHONE.matcher(result).replaceAll("[手机号已脱敏]");
        result = EMAIL.matcher(result).replaceAll("[邮箱已脱敏]");
        return result;
    }
}
