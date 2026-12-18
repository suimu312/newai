package com.zzjiang.newai;

/**
 * 联网搜索助手：使用开启 search 的 qwen-max 模型
 */
public interface WebSearchService {

    String chat(String prompt);

}