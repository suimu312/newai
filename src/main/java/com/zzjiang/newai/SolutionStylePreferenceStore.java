package com.zzjiang.newai;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 会话级「题解风格」偏好，按 memoryId 隔离。
 *
 * 核心：风格与语言绑定，选博主即选定语言，二者不再各自为政，输出风格因此统一。
 * - 代码随想录（Carl）风格 -> C++（默认）
 * - 灵茶山艾府（灵神）风格 -> Python
 *
 * 切换关键词：
 * - "代码随想录 / 随想录 / Carl / 卡尔"  -> 切到随想录风格（C++）
 * - "灵茶山艾府 / 灵茶 / 灵神 / 艾府"     -> 切到灵神风格（Python）
 * - 兼容旧习惯："用 C++" 等价于选随想录，"用 Python" 等价于选灵神；
 *   若临时说"用 Java / Go ..."等没有对应博主的语言，则仅这一条覆盖语言，不改变会话风格锚点。
 */
@Component
public class SolutionStylePreferenceStore {

    public enum Style {
        CARL("代码随想录", "C++", """
                你在讲解算法题时，模仿「代码随想录」（Carl）的题解风格：
                - 结构固定为：① 题目大意与考察点 → ② 解题思路（强调"为什么想到这个方法"，用通俗语言和生活化类比引入）→ ③ 算法原理与模拟过程（把抽象步骤拆成能一步步跟着走的流程）→ ④ 完整可运行代码 → ⑤ 复杂度分析 → ⑥ 同类题目与易错点提醒。
                - 语气像耐心讲课的老师，口语化、循序渐进，常用"我们再来看""这里要特别注意"这类引导语。
                - 特别重视边界条件与易错点的剖析，宁可多解释一句，也不要一笔带过。
                - 代码要有清晰的中文注释，关键步骤逐行说明；变量命名直观，不追求炫技的简写。
                - 每道题都要讲清"是怎么想到的"思考路径，而不只是给出最终答案。
                """),
        LINGSHEN("灵茶山艾府", "Python", """
                你在讲解算法题时，模仿「灵茶山艾府」（灵神）的题解风格：
                - 从问题的数学本质切入，先讲清"为什么"，再给出严密推导；善于把具体问题归纳成通用的模板与思维框架。
                - 强调"如何想到"：展示从朴素做法到最优解的优化链条（如从暴力到双指针 / 前缀和 / 二分 / 动态规划），让读者理解每一步改进的动机。
                - 讲解精炼、逻辑紧凑，不堆砌口水话；多用"考虑""等价于""可以发现"这类推理式表达。
                - 给出简洁优雅的代码，善用语言标准库（排序、堆、哈希表、双指针等）与惯用写法，避免冗长模板代码；变量命名简洁。
                - 时间与空间复杂度分析严谨到位，并指出可优化之处。
                - 适当给出一题多解或推广，帮助举一反三。
                """);

        public final String name;
        public final String language;
        public final String guide;

        Style(String name, String language, String guide) {
            this.name = name;
            this.language = language;
            this.guide = guide;
        }
    }

    /** 一次解析的结果：会话风格 + 本条消息实际使用的语言 + 风格提示词 */
    public record Resolution(String styleName, String language, String guide) {}

    private static final Style DEFAULT_STYLE = Style.CARL;

    // key = memoryId, value = 会话锁定的风格
    private final Map<Integer, Style> styles = new ConcurrentHashMap<>();

    private static final Pattern CARL_PATTERN = Pattern.compile(
            "代码随想录|随想录|carl|卡尔", Pattern.CASE_INSENSITIVE);
    private static final Pattern LING_PATTERN = Pattern.compile(
            "灵茶山艾府|灵茶|灵神|艾府|lingshen", Pattern.CASE_INSENSITIVE);

    // 语言别名 -> 规范名。长的放前面，避免 C 抢先匹配 C++/C#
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

    // 有对应博主的语言：C/C++ -> 随想录，Python -> 灵神
    private static final Map<String, Style> LANG_TO_STYLE = Map.of(
            "c++", Style.CARL,
            "c", Style.CARL,
            "python", Style.LINGSHEN
    );

    private static final Pattern LANG_SWITCH_PATTERN = buildLangPattern();

    private static Pattern buildLangPattern() {
        String langs = ALIASES.keySet().stream()
                .sorted((a, b) -> Integer.compare(b.length(), a.length()))
                .map(Pattern::quote)
                .reduce((a, b) -> a + "|" + b)
                .orElse("");
        return Pattern.compile("(?:用|改用|换成|切换到|切换成|改用为|使用|换为)\\s*(" + langs + ")(?![A-Za-z])",
                Pattern.CASE_INSENSITIVE);
    }

    /** 解析本条消息，更新并返回该会话生效的题解风格与语言。 */
    public Resolution resolve(int memoryId, String message) {
        Style current = styles.getOrDefault(memoryId, DEFAULT_STYLE);
        if (message != null) {
            // 1) 博主风格切换（优先级最高）
            if (LING_PATTERN.matcher(message).find()) {
                current = Style.LINGSHEN;
            } else if (CARL_PATTERN.matcher(message).find()) {
                current = Style.CARL;
            }
            styles.put(memoryId, current);

            // 2) 语言指令：C++/Python 映射到风格；其他语言仅本条临时覆盖
            Matcher m = LANG_SWITCH_PATTERN.matcher(message);
            if (m.find()) {
                String key = m.group(1).toLowerCase();
                String canonical = ALIASES.getOrDefault(key, current.language);
                Style mapped = LANG_TO_STYLE.get(canonical.toLowerCase());
                if (mapped != null) {
                    current = mapped;
                    styles.put(memoryId, current);
                    return new Resolution(current.name, current.language, current.guide);
                }
                return new Resolution(current.name, canonical, current.guide);
            }
        }
        return new Resolution(current.name, current.language, current.guide);
    }

    /** 查询当前会话风格（不改动），供展示/调试用 */
    public String currentName(int memoryId) {
        return styles.getOrDefault(memoryId, DEFAULT_STYLE).name;
    }
}
