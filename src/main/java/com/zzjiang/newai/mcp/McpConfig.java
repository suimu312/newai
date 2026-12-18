package com.zzjiang.newai.mcp;

import dev.langchain4j.mcp.McpToolProvider;
import dev.langchain4j.mcp.client.DefaultMcpClient;
import dev.langchain4j.mcp.client.McpClient;
import dev.langchain4j.mcp.client.transport.stdio.StdioMcpTransport;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * MCP 配置：通过 stdio 启动本地 MCP 服务器，并把它暴露的工具注册给 AI 服务
 */
@Slf4j
@Configuration
public class McpConfig {

    @Bean
    public McpToolProvider mcpToolProvider() {
        try {
            // stdio 传输：以子进程方式启动 MCP 服务器
            // Windows 下 npx 是 npx.cmd，必须走 cmd /c 才能被 Java 进程拉起
            StdioMcpTransport transport = StdioMcpTransport.builder()
                    .command(List.of("cmd", "/c", "npx", "-y", "@modelcontextprotocol/server-everything@0.6.2"))
                    .logEvents(true)
                    .build();

            McpClient mcpClient = DefaultMcpClient.builder()
                    .key("everything-mcp")
                    .transport(transport)
                    .build();

            return McpToolProvider.builder()
                    .mcpClients(mcpClient)
                    .failIfOneServerFails(false)
                    .build();
        } catch (Exception e) {
            log.warn("MCP 客户端启动失败，已跳过 MCP 工具：{}", e.getMessage());
            return McpToolProvider.builder().mcpClients(List.of()).build();
        }
    }

}
