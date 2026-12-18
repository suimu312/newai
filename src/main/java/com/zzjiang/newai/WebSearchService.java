package com.zzjiang.newai;

import dev.langchain4j.service.TokenStream;

/**
 * 联网搜索助手：使用开启 search 的 qwen-max 模型
 */
public interface WebSearchService {

    String chat(String prompt);

    /** 流式联网问答 */
    TokenStream chatStream(String prompt);

}