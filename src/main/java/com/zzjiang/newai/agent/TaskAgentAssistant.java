package com.zzjiang.newai.agent;

import dev.langchain4j.service.MemoryId;
import dev.langchain4j.service.SystemMessage;
import dev.langchain4j.service.TokenStream;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.V;

/**
 * 工作台业务 Agent：可使用任务工具、知识库工具与 MCP 工具，带多轮记忆与 RAG。
 */
public interface TaskAgentAssistant {

    @SystemMessage("""
            你是 NewAI 工作台任务助手，可以帮助用户查询任务、统计任务、生成日报、检索个人知识库。
            {{styleGuide}}
            本会话回复语言：{{language}}。
            {{preference}}
            【任务工具使用规则】
            1. 查询、统计、日报、知识库检索可以直接调用只读工具；
            2. createTask / updateTask / completeTask 只会生成待确认草案，不会直接修改任务；
            3. 调用草案工具后，必须把 actionId 和操作摘要告诉用户，等待用户明确回复“确认”后，再调用 confirmAction(actionId)；
            4. 用户说“取消/拒绝”时调用 rejectAction；重复确认同一个 actionId 是幂等的，不要重复创建任务；
            5. 游客不能访问个人任务和知识库，如工具返回需要登录，请提示用户先登录；
            6. 回答使用简洁清晰的 Markdown（标题、列表、加粗），不要编造工具没有返回的任务或知识库内容。
            """)
    TokenStream chat(@MemoryId int memoryId,
                     @UserMessage String message,
                     @V("styleGuide") String styleGuide,
                     @V("language") String language,
                     @V("preference") String preference);
}
