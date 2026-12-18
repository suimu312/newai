package com.zzjiang.newai;

import dev.langchain4j.data.message.UserMessage;

import dev.langchain4j.service.SystemMessage;


public interface AiService {
    String chat(String prompt);
    String chatWithMessage(UserMessage userMessage);
    @SystemMessage(fromResource = "system-prompt.txt")
    String chatWithSystem(String message);
    String chatWithRag(String message);
    String chatWithTools(String message);
    String chatWithMcp(String message);
}