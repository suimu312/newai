package com.zzjiang.newai;

import dev.langchain4j.community.model.dashscope.QwenChatModel;
import dev.langchain4j.community.model.dashscope.QwenStreamingChatModel;
import dev.langchain4j.service.AiServices;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 联网搜索：qwen-max 开启 enableSearch
 */
@Configuration
public class WebSearchConfig {

    @Value("${langchain4j.community.dashscope.chat-model.api-key}")
    private String apiKey;

    @Value("${langchain4j.community.dashscope.chat-model.model-name}")
    private String modelName;

    @Bean
    public WebSearchService webSearchService() {
        QwenChatModel searchModel = QwenChatModel.builder()
                .apiKey(apiKey)
                .modelName(modelName)
                .enableSearch(true)
                .build();

        QwenStreamingChatModel searchStreamingModel = QwenStreamingChatModel.builder()
                .apiKey(apiKey)
                .modelName(modelName)
                .enableSearch(true)
                .build();

        return AiServices.builder(WebSearchService.class)
                .chatModel(searchModel)
                .streamingChatModel(searchStreamingModel)
                .build();
    }

}
