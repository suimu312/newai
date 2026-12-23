package com.zzjiang.newai.mcp;

import dev.langchain4j.mcp.McpToolProvider;
import dev.langchain4j.mcp.client.DefaultMcpClient;
import dev.langchain4j.mcp.client.McpClient;
import dev.langchain4j.mcp.client.transport.stdio.StdioMcpTransport;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * MCP 配置：通过 stdio 启动本地 MCP 服务器，并把它暴露的工具注册给 AI 服务。
 * 测试/CI 环境可通过 app.mcp.enabled=false 关闭，避免拉起 npx 子进程。
 */
@Slf4j
@Configuration
public class McpConfig {

    @Bean
    public McpToolProvider mcpToolProvider(@Value("${app.mcp.enabled:true}") boolean enabled) {
        if (!enabled) {
            log.info("MCP 已关闭（app.mcp.enabled=false），跳过 npx 子进程启动");
            return McpToolProvider.builder().mcpClients(List.of()).build();
        }
        try {
            // stdio 传输：以子进程方式启动 MCP 服务器
            // Windows 下 npx 是 npx.cmd，必须走 cmd /c；Linux/Docker 直接执行 npx
            boolean windows = System.getProperty("os.name", "").toLowerCase().contains("win");
            List<String> command = windows
                    ? List.of("cmd", "/c", "npx", "-y", "@modelcontextprotocol/server-everything@0.6.2")
                    : List.of("npx", "-y", "@modelcontextprotocol/server-everything@0.6.2");
            StdioMcpTransport transport = StdioMcpTransport.builder()
                    .command(command)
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
