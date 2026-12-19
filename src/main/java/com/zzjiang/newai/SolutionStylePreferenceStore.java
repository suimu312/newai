package com.zzjiang.newai;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 会话级「编码风格」偏好，按 memoryId 隔离。
 *
 * 核心：编码风格与语言绑定，选博主即选定一整套写代码习惯（命名 / 缩进 / 注释 / 结构），
 * 让 AI 每次产出的代码都是同一套样子，便于初学者对照学习，而不是每次变换写法。
 * - 代码随想录（Carl）风格 -> C++（默认）
 * - 灵茶山艾府（灵神）风格 -> Python
 *
 * 切换关键词：
 * - "代码随想录 / 随想录 / Carl / 卡尔"  -> 切到随想录的 C++ 编码风格
 * - "灵茶山艾府 / 灵茶 / 灵神 / 艾府"     -> 切到灵神的 Python 编码风格
 * - 兼容旧习惯："用 C++" 等价于选随想录，"用 Python" 等价于选灵神；
 *   若临时说"用 Java / Go ..."等没有对应博主的语言，则仅这一条覆盖语言，编码风格规范保持不变。
 */
@Component
public class SolutionStylePreferenceStore {

    public enum Style {
        CARL("代码随想录", "C++", """
                你在编写代码时，严格遵循「代码随想录」（Carl）那套固定的 C++ 编码习惯。无论题目是什么，每次生成的代码都必须保持完全一致的写法，便于初学者对照学习：
                - 整体形式：采用 LeetCode 的 `class Solution` 形式；按需 `#include`（如 <vector>/<algorithm>/<unordered_map> 等）并写 `using namespace std;`，代码完整可直接运行。
                - 变量命名：用有意义的英文单词或通用缩写（left、right、mid、ans、result、res、count 等）；循环下标才用 i/j/k，不用无含义的单字母表示业务变量。
                - 排版缩进：统一 4 个空格缩进；左花括号跟在语句行尾，右花括号独占一行；一行只做一件事，运算符两侧留空格。
                - 注释习惯：在每段关键逻辑的上方用简短中文注释说明"这一步在做什么"，注释紧贴代码、不写长篇大论。
                - 代码结构：固定顺序为「声明并初始化变量 → 核心处理（循环/递归）→ return 结果」；变量先定义后使用，不把多步塞进一行，不用炫技的压缩写法。
                - 一致性要求：命名规则、缩进、注释位置、结构顺序在所有题目中保持完全统一，绝不因为题目不同而改变写法风格。
                """),
        LINGSHEN("灵茶山艾府", "Python", """
                你在编写代码时，严格遵循「灵茶山艾府」（灵神）那套固定的 Python 编码习惯。无论题目是什么，每次生成的代码都必须保持完全一致的写法，便于初学者对照学习：
                - 整体形式：采用 LeetCode 的 `class Solution` 形式，方法带完整的类型注解（如 `def f(self, nums: List[int]) -> int:`），代码完整可直接运行。
                - 变量命名：简洁为主，常用短名（l、r、ans、s、n、k 等）但含义清楚；函数名用小写加下划线，常量用大写；不用无意义的名字。
                - 排版缩进：统一 4 个空格缩进，遵循 PEP8；运算符两侧留空格，一行一个语句。
                - Python 惯用法：善用标准库与语言特性，如列表推导、`zip`、`enumerate`、`bisect`、`heapq`、`defaultdict`、双指针等；能用简洁表达式解决的，不写冗长循环。
                - 注释习惯：只在不易看懂的关键技巧处加一行简短中文注释，其余靠清晰的命名和结构自解释，不堆砌注释。
                - 代码结构：固定顺序为「初始化 → 核心处理 → 返回结果」；保持简洁紧凑但可读，不用晦涩的压缩技巧。
                - 一致性要求：命名规则、缩进、惯用法、注释密度在所有题目中保持完全统一，绝不因为题目不同而改变写法风格。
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

    /** 一次解析的结果：会话风格 + 本条消息实际使用的语言 + 编码风格规范 */
    public record Resolution(String styleName, String language, String guide) {}

    private static final Style DEFAULT_STYLE = Style.CARL;

    // key = memoryId, value = 会话锁定的编码风格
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

    /** 解析本条消息，更新并返回该会话生效的编码风格与语言。 */
    public Resolution resolve(int memoryId, String message) {
        Style current = styles.getOrDefault(memoryId, DEFAULT_STYLE);
        if (message != null) {
            // 1) 博主编码风格切换（优先级最高）
            if (LING_PATTERN.matcher(message).find()) {
                current = Style.LINGSHEN;
            } else if (CARL_PATTERN.matcher(message).find()) {
                current = Style.CARL;
            }
            styles.put(memoryId, current);

            // 2) 语言指令：C++/Python 映射到风格；其他语言仅本条临时覆盖，编码规范不变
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
