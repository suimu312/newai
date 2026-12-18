# 智语 · Java AI Agent 智能问答助手

> 基于 **Spring Boot 3.5 + LangChain4j 1.17 + 通义千问** 构建的 Java AI Agent 应用。不是简单聊天 Demo：实现了 **RAG 检索增强、Tool Calling、MCP 工具接入、联网搜索路由**，并补齐了 **真 SSE 流式、会话持久化、链路追踪、三层评测、输入输出双层护栏** 等工程化能力。

![Java](https://img.shields.io/badge/Java-21-orange?logo=openjdk)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5-green?logo=springboot)
![LangChain4j](https://img.shields.io/badge/LangChain4j-1.17.2-blue)
![Qwen](https://img.shields.io/badge/Model-Qwen%20Max-purple)
![MySQL](https://img.shields.io/badge/MySQL-8%2B-blue?logo=mysql)
![Redis](https://img.shields.io/badge/Redis-optional-red?logo=redis)
![Tests](https://img.shields.io/badge/Tests-28%20passed-brightgreen)

---

## 核心亮点

| 能力 | 实现 | 解决的问题 |
|---|---|---|
| **真 SSE 流式** | LangChain4j 原生 `TokenStream` 逐 token 推送 | 首字响应更快，非"等全文再一次性返回"的伪流式 |
| **会话记忆持久化** | `ChatMemoryStore` + MySQL，按 `memoryId` 隔离 | 进程重启后对话历史不丢，多用户会话不串 |
| **Redis 缓存层** | Cache-aside + 写穿透 + TTL + 熔断降级 | 加速热会话读取，Redis 挂了自动降级到 MySQL 不中断 |
| **智能路由** | 关键词判定本地知识库 / 联网搜索 | 内部问题走 RAG，实时问题（行情/新闻/天气）走联网 |
| **三层评测体系** | 路由 / 护栏 / 回答分层统计 + **严重错误一票否决** | 用量化指标衡量 Agent 质量，而非"看着能跑就行" |
| **双层护栏** | 输入侧中文敏感词 + 提示注入检测；输出侧 PII 脱敏 | 拦恶意输入、防隐私泄露 |
| **全链路可观测** | `traceId` 写入 MDC 与响应头 | 一次请求的所有日志可按 `traceId` 串联 |

---

## 技术架构

```mermaid
flowchart TB
    Client[前端 / curl] --> Filter[TraceIdFilter<br/>生成 traceId → MDC]
    Filter --> Controller[AiChatController<br/>SSE 流式接口]

    Controller --> Stream[AiChatStreamService]
    Stream --> Router{RouteResolver<br/>路由判定}

    Router -->|实时类问题| Web[WebSearchService<br/>qwen-max enableSearch]
    Router -->|本地知识问题| Assistant[StreamingChatAssistant<br/>qwen-max]

    Assistant --> RAG[RAG 检索增强]
    Assistant --> Tools[Tool Calling / MCP 工具]
    Assistant --> Memory[(MySQL<br/>会话记忆)]

    RAG --> Docs[docs/*.md]
    RAG --> Vec[(EmbeddingStore<br/>text-embedding-v4)]

    subgraph Guard[安全护栏]
        InGuard[输入护栏<br/>敏感词 / 提示注入]
        OutGuard[输出护栏<br/>PII 脱敏]
    end

    Web --> InGuard
    Assistant --> InGuard
    InGuard --> OutGuard

    subgraph Obs[可观测与评测]
        Trace[traceId 日志]
        Eval[AgentEvaluator<br/>路由/护栏/回答三层]
    end

    Filter -.-> Trace
    Assistant -.-> Eval
```

---

## 三条核心链路

### 1️⃣ RAG 检索增强问答

```
docs/*.md → 段落切分(1000字符/重叠200) → 附加文件名元数据
         → text-embedding-v4 向量化 → EmbeddingStore
         → 相似度检索(top5, minScore=0.75) → 注入上下文 → qwen-max 生成
```

知识库素材位于 `src/main/resources/docs/`（Linux 操作课程文档）。检索器对每段文本附加来源文件名，便于回答溯源；相似度阈值过滤低相关片段，减少幻觉。

**接口**：`POST /api/rag`　请求体 `{"message": "Ubuntu 下如何查看端口占用？"}`

### 2️⃣ Tool Calling + MCP 工具接入

- **内置工具**：`ListMyChapters` —— 让模型自主判断何时调用，罗列课程章节标题。
- **MCP 接入**：通过 `McpConfig` 以 stdio 方式接入外部 MCP 工具服务，由 LangChain4j 的 `McpToolProvider` 统一暴露给模型。

**接口**：`POST /api/tools`　请求体 `{"message": "帮我列一下有哪些章节"}`

### 3️⃣ 联网搜索路由

`RouteResolver` 判定问题是否属于实时类（行情、新闻、天气、最新资讯等关键词）：命中则走 `WebSearchService`（开启 `enableSearch` 的 qwen-max），否则走本地 RAG + 工具链路。路由逻辑抽为独立类，**评测与实际运行共用同一份判定**，避免"评测测一套、线上跑一套"的漂移。

**接口**：`POST /api/websearch`　请求体 `{"message": "今天的黄金价格"}`

---

## 工程化能力

### 真 SSE 流式输出

`GET /ai/chat?memoryId=xxx&message=xxx` 返回 `SseEmitter`，事件序列：

```
event: ping     data: connected        ← 立即建立连接，避免代理缓冲
event: token    data: 你好             ← 逐 token 推送
event: token    data: ，我是编程助手
...
event: done     data: [DONE]           ← 结束
```

> 实现要点：DashScope starter 不会自动注册 `StreamingChatModel` Bean，需手动构建 `QwenStreamingChatModel`；流式下输出护栏对逐 token 无效，因此只接在同步链路。

### 会话记忆持久化 + Redis 缓存

`MySQLChatMemoryStore` 实现 LangChain4j 的 `ChatMemoryStore` 接口，用 `ChatMessageSerializer` 将消息序列化为 JSON 存入 `chat_memory` 表，通过 `ON DUPLICATE KEY UPDATE` 覆盖更新。表结构见 `schema.sql`（`spring.sql.init.mode=always` 自动建表）。

在此之上，`RedisCachedChatMemoryStore` 以装饰器模式叠加缓存层：

- **Cache-aside 读**：先查 Redis（`newai:chat:{memoryId}`），命中直接反序列化返回；未命中回源 MySQL 并回填，缓存带 TTL（默认 1800 秒）。
- **写穿透**：先写 MySQL（主存储，保证不丢），成功后同步更新 Redis。
- **删除双清**：MySQL 与 Redis 同时删除，避免缓存残留。
- **熔断降级**：Redis 一旦异常即通过 `AtomicBoolean` 熔断，后续请求直接走 MySQL，项目不会因 Redis 挂掉而不可用。
- **灰度开关**：`app.memory.redis-enabled` 控制是否启用缓存。未部署 Redis 的环境把它设为 `false`，则不接触 Redis、零侵入；已部署 Redis 设为 `true` 即启用。

> 所有 AiService 与手工记忆服务统一注入缓存版 store，切换对上层透明。缓存逻辑有 6 个 Mockito 单测（命中 / 回源回填 / 写穿透 / 熔断降级 / 开关关闭 / 双清），不依赖真实 Redis。

### traceId 链路追踪

`TraceIdFilter`（`OncePerRequestFilter`）为每个请求生成 traceId 写入 SLF4J MDC，并通过响应头 `X-Trace-Id` 回传。日志格式配置为 `[%X{traceId:-}]`，实测响应头与日志行中的 traceId 完全一致。

### Agent 评测体系

沿用"三层评测 + 一票否决"的设计（与另一个多智能体项目的方法论一致）：

- **路由层**：判定结果 vs 期望意图的准确率
- **护栏层**：恶意输入必须拦下、正常输入必须放行
- **回答层**：必含关键词命中率 + 响应延迟统计（通过 `AnswerProvider` 注入，测试传桩、生产可接真实模型）

`EvalReport` 计算各层通过率的均值作为**北极星分**；一旦存在严重错误（如护栏漏拦截、回答与问题完全不符），门控直接判不通过、北极星分归零。测试见 `AgentEvaluatorTest`。

### 双层护栏

- **输入**（`SafeInputGuardrail`）：中文敏感词表 + 提示注入模式检测，命中即拒答。
- **输出**（`SafeOutputGuardrail`）：正则识别手机号 / 身份证 / 邮箱等 PII 并脱敏，脱敏后用 `successWith(text)` 返回改写文本。

---

## 快速开始

### 前置条件

- JDK 21、Maven（或用仓库自带 `mvnw`）
- MySQL 8+（本文以本地 `localhost:3306` 为例）
- 阿里云百炼 API Key（通义千问）
- Redis（**可选**：不装也能跑，装了可开启会话缓存加速）

### 1. 配置环境变量

```bash
# Windows PowerShell
$env:DASHSCOPE_API_KEY = "你的百炼API-Key"
$env:MYSQL_PASSWORD   = "你的MySQL密码"
# MYSQL_USER 可选，默认 root
```

> 密钥一律通过环境变量注入，**不要写进任何文件**。`application.yml` 中使用 `${DASHSCOPE_API_KEY}` / `${MYSQL_PASSWORD}` 占位符。

### 2. 建库

```sql
CREATE DATABASE IF NOT EXISTS newai DEFAULT CHARACTER SET utf8mb4;
```

表由 `schema.sql` 在应用启动时自动创建，无需手动建表。

### 3. 启动与测试

```bash
./mvnw spring-boot:run     # 启动服务，端口 8080
./mvnw test                # 运行全部测试（28 个）
```

### 4.（可选）开启 Redis 会话缓存

不装 Redis 时跳过此步，项目走纯 MySQL，功能不受影响。装好 Redis 后：

```yaml
# application.yml
app:
  memory:
    redis-enabled: true      # 已部署 Redis 时设为 true；未部署则设 false
    redis-ttl-seconds: 1800  # 缓存过期时间
```

启动后可用 `redis-cli keys "newai:chat:*"` 观察缓存键，验证命中/回填。若 Redis 中途挂掉，日志会出现一次"已熔断降级到 MySQL"，随后请求自动走 MySQL，服务不中断。

### 5. 体验流式对话

```bash
curl -N "http://localhost:8080/ai/chat?memoryId=1001&message=你好，介绍一下你自己"
```

打开静态页面：`http://localhost:8080/index.html`、`chat.html`、`acceptance.html`。

---

## API 一览

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/ai/chat?memoryId=&message=` | SSE 真流式对话（主接口） |
| `POST` | `/api/chat` | 普通对话 |
| `POST` | `/api/rag` | 基于本地文档的 RAG 问答 |
| `POST` | `/api/tools` | Tool Calling / 章节查询 |
| `POST` | `/api/websearch` | 联网搜索 |

---

## 测试

`mvn test` 共 **28 个用例，全部通过**，覆盖：普通对话、RAG、工具调用、MCP、联网搜索、会话记忆、输入/输出护栏、评测器一票否决逻辑、Redis 缓存层（命中/回源/写穿透/熔断/开关/双清）、Spring 上下文装配等。其中路由、护栏、评测、缓存层均为不依赖外网/Redis 的纯规则测试。

---

## 项目结构

```
src/main/java/com/zzjiang/newai/
├── AiServiceFactory.java          # AiService / 流式助手 Bean 装配中心
├── AiChatStreamService.java       # 路由 + 流式编排
├── RAGConfig.java                 # 文档切分 / 向量化 / 检索器
├── StreamingChatAssistant.java    # 流式对话接口
├── config/TraceIdFilter.java      # traceId 过滤器
├── controller/                    # SSE 与 REST 接口
├── evaluation/                    # RouteResolver / AgentEvaluator / EvalReport
├── guardrail/                     # SafeInputGuardrail / SafeOutputGuardrail
├── memory/MySQLChatMemoryStore.java       # 会话记忆持久化（主存储）
├── memory/RedisCachedChatMemoryStore.java # Redis 缓存装饰器（可选）
├── mcp/McpConfig.java             # MCP 工具接入
└── tools/ListMyChapters.java      # 自定义工具
src/main/resources/
├── application.yml                # 配置（密钥走环境变量）
├── schema.sql                     # 会话记忆表
├── docs/                          # RAG 知识库素材
└── static/                        # 演示页面
```

---

## 已知限制

- **文档向量仍为内存态**：`EmbeddingStore` 使用 `InMemoryEmbeddingStore`，服务重启后需重新灌入文档（会话记忆已持久化到 MySQL）。如需持久化向量，可替换为 pgvector。
- **Redis 缓存需显式开启**：`app.memory.redis-enabled` 设 `true` 启用缓存，设 `false` 或未部署 Redis 时走纯 MySQL（首次请求会触发一次熔断告警后自动降级，不影响可用性）。
- **评测的回答层默认用桩**：真实模型评测需注入自己的 `AnswerProvider`，避免常规测试产生外网调用与费用。

---

## 技术栈

Spring Boot 3.5 · Java 21 · LangChain4j 1.17.2 · DashScope(通义千问 qwen-max / text-embedding-v4) · MySQL · Spring JDBC · Redis(可选) · MCP · SSE · JUnit
