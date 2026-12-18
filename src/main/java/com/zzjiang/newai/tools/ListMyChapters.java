package com.zzjiang.newai.tools;

import dev.langchain4j.agent.tool.Tool;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
public class ListMyChapters {

    private static final Pattern ARTICLE_URL_PATTERN =
            Pattern.compile("https://daodog55\\.github\\.io/\\d{4}/\\d{2}/\\d{2}/([^/]+)/?$");

    /**
     * 获取 Linux 课程博客站点的所有章节标题
     *
     * @return 章节标题列表，若失败则返回错误信息
     */
    @Tool(name = "linuxCourseChapterList", value = """
            Retrieves the list of all chapter titles from the Linux course blog (daodog55.github.io).
            Use this tool when the user asks what chapters/lessons the linux course covers.
            """)
    public String listChapters() {
        String url = "https://daodog55.github.io/";
        Document doc;
        try {
            doc = Jsoup.connect(url)
                    .userAgent("Mozilla/5.0")
                    .timeout(5000)
                    .get();
        } catch (IOException e) {
            log.error("get web error", e);
            return "获取章节列表失败：" + e.getMessage();
        }

        Set<String> chapters = new LinkedHashSet<>();
        for (Element link : doc.select("a[href]")) {
            String href = link.absUrl("href");
            Matcher matcher = ARTICLE_URL_PATTERN.matcher(href);
            if (matcher.find()) {
                String title = link.text().trim();
                if (!title.isEmpty()) {
                    chapters.add(title);
                }
            }
        }
        return String.join("\n", chapters);
    }

}
