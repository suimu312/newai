package com.zzjiang.newai;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 会话级编程语言偏好：按 memoryId 隔离。
 * - 默认 C++：用户没指定语言时一律用 C++ 作答
 * - 识别"用 Java""改用 Python""换成 Go"等指令后切换，并记住，后续同一会话沿用
 *
 * 仅识别带切换动词的表达（用/改用/换成/切换到/使用），
 * 避免"Java 和 C++ 有什么区别"这类问题被误判为切换指令。
 */
@Component
public class LanguagePreferenceStore {

    public static final String DEFAULT_LANGUAGE = "C++";

    // key = memoryId, value = 规范语言名
    private final Map<Integer, String> preferences = new ConcurrentHashMap<>();

    // 语言别名 → 规范名。长的放前面，避免 C 抢先匹配 C++/C#
    private static final Map<String, String> ALIASES = Map.ofEntries(
            Map.entry("c++", "C++"),
            Map.entry("c语言", "C"),
            Map.entry("c#", "C#"),
            Map.entry("javascript", "JavaScript"),
            Map.entry("typescript", "TypeScript"),
            Map.entry("golang", "Go"),
            Map.entry("python", "Python"),
            Map.entry("kotlin", "Kotlin"),
            Map.entry("swift", "Swift"),
            Map.entry("java", "Java"),
            Map.entry("rust", "Rust"),
            Map.entry("php", "PHP"),
            Map.entry("go", "Go"),
            Map.entry("js", "JavaScript"),
            Map.entry("ts", "TypeScript"),
            Map.entry("c", "C")
    );

    // 切换动词 + 语言名。按别名长度降序生成，避免短别名先命中
    private static final Pattern SWITCH_PATTERN = buildPattern();

    private static Pattern buildPattern() {
        String langs = ALIASES.keySet().stream()
                .sorted((a, b) -> Integer.compare(b.length(), a.length()))
                .map(LanguagePreferenceStore::quote)
                .reduce((a, b) -> a + "|" + b)
                .orElse("");
        // 用后向断言确保语言名后面不是字母，避免 "java" 命中 "javascript" 的前缀
        return Pattern.compile("(?:用|改用|换成|切换到|切换成|改用为|使用|换为)\\s*(" + langs + ")(?![A-Za-z])",
                Pattern.CASE_INSENSITIVE);
    }

    private static String quote(String s) {
        return java.util.regex.Pattern.quote(s);
    }

    /**
     * 解析本条消息：命中切换指令则更新偏好；返回该会话最终生效的语言。
     */
    public String resolve(int memoryId, String message) {
        if (message != null) {
            Matcher m = SWITCH_PATTERN.matcher(message);
            if (m.find()) {
                String key = m.group(1).toLowerCase();
                String canonical = ALIASES.getOrDefault(key, DEFAULT_LANGUAGE);
                preferences.put(memoryId, canonical);
            }
        }
        return preferences.getOrDefault(memoryId, DEFAULT_LANGUAGE);
    }

    /** 查询当前会话语言（不改动），供展示用 */
    public String current(int memoryId) {
        return preferences.getOrDefault(memoryId, DEFAULT_LANGUAGE);
    }
}
