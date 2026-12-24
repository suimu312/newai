# 智语 · Java AI Agent 智能问答助手

> 基于 **Spring Boot 3.5 + LangChain4j 1.17 + 通义千问** 构建的 Java AI Agent 应用。不是简单聊天 Demo：实现了 **RAG 检索增强、Tool Calling、MCP 工具接入、联网搜索路由**，并补齐了 **真 SSE 流式、会话持久化、链路追踪、三层评测、输入输出双层护栏** 等工程化能力。

![Java](https://img.shields.io/badge/Java-21-orange?logo=openjdk)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5-green?logo=springboot)
![LangChain4j](https://img.shields.io/badge/LangChain4j-1.17.2-blue)
![Qwen](https://img.shields.io/badge/Model-Qwen%20Max-purple)
![MySQL](https://img.shields.io/badge/MySQL-8%2B-blue?logo=mysql)
![Redis](https://img.shields.io/badge/Redis-optional-red?logo=redis)
![Tests](https://img.shields.io/badge/Tests-78%20passed-brightgreen)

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
$env:JWT_SECRET       = "至少32字节的随机密钥，用于签发工作台登录Token"
# 可选：$env:REDIS_ENABLED = "true" 开启 Redis 会话缓存
# 可选：$env:MYSQL_USER = "root"（默认 root）
```

> 密钥一律通过环境变量注入，**不要写进任何文件**。`application.yml` 中使用 `${DASHSCOPE_API_KEY}` / `${MYSQL_PASSWORD}` / `${JWT_SECRET}` 占位符。

### 2. 建库

```sql
CREATE DATABASE IF NOT EXISTS newai DEFAULT CHARACTER SET utf8mb4;
```

表由 `schema.sql` 在应用启动时自动创建，无需手动建表。

### 3. 启动与测试

```bash
./mvnw spring-boot:run     # 启动服务，端口 8080
./mvnw test                # 运行全部测试（78 个，26 个测试类）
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

打开静态页面：`http://localhost:8080/index.html`、`chat.html`、`acceptance.html`、`workbench/index.html`（个人工作台：支持注册/登录、任务云同步、受 JWT 保护的 `/api/ai/chat` 流式助手与 RAG 知识库管理接口）。

---

## 工作台后端增强（鉴权 / 任务 / 持久化 RAG / 测试 CI）

### 1. JWT 鉴权、用户/游客隔离与多会话

- `AuthFilter` 保护除登录/注册/游客签发外的全部 `/api/**`。
- `JwtService` 使用 JDK `HmacSHA256` 签发/校验 HS256 JWT：登录用户 subject=userId；游客由服务端生成 `guestId` 并签发游客 JWT，只能访问会话与 AI 接口，访问任务/知识库返回 403。
- `PasswordHasher` 使用 PBKDF2WithHmacSHA256 + 随机盐存储密码。
- `POST /api/auth/register`、`POST /api/auth/login` 返回 `{ token, user }`；`POST /api/auth/guest` 返回游客 `{ token, guestId }`；`GET /api/auth/me` 返回当前用户。
- 多会话：`chat_conversation` 表保存 `owner_type/owner_key`，`GET/POST/PATCH/DELETE /api/conversations` 均校验会话归属；会话 id 同时作为 LangChain4j memoryId，登录用户和游客各自拥有独立会话空间。
- 统一聊天接口为 `POST /api/ai/chat`，JSON Body `{ conversationId, message }`，必须携带 `Authorization: Bearer <token>`，服务端校验 conversationId 归属，并支持不传 conversationId 时自动创建会话。旧版免登录 `GET /ai/chat` 已下线并返回 410。
- 流式输出使用 `StreamingRedactor` 滑动缓冲增量脱敏：跨 token 的手机号、邮箱、身份证号在服务端缓冲判断后再推送，原始敏感信息不会发送到客户端。
- AI 请求资源控制：每用户/游客 60 秒最多 20 次请求、最多 2 路并发生成；消息长度上限 4000 字；SSE 超时 120 秒。
- 生产环境请设置 `JWT_SECRET`（至少 32 字节）与 `APP_ALLOWED_ORIGINS`。

### 1.1 业务 Agent、写操作确认与幂等

- 新增 `TaskAgentService` / `TaskAgentTools`：每次请求按当前用户与会话构建独立 Agent，工具实例绑定 `userId`，模型无法通过参数越权访问他人任务。
- 读工具：`listTasks`、`getTaskStatistics`、`generateDailyReport`、`searchKnowledge`；写工具：`createTask`、`updateTask`、`completeTask` 只生成 `PENDING` 草案，不会直接改任务。
- `confirmAction(actionId)` 才会真正写入任务；`rejectAction(actionId)` 拒绝草案；`agent_action` 表按 `(user_id, idempotency_key)` 唯一约束 + 事务行锁，重复确认或重复提案幂等。
- 每次工具调用写入 `agent_tool_log` 审计表（工具名、参数摘要、成功/失败、错误、耗时），可通过 `GET /api/agent/logs` 查询；`GET /api/agent/actions`、`POST /api/agent/actions/{id}/confirm|reject` 支持查看与手动确认/拒绝。

### 1.2 Redis 缓存一致性、三态熔断与上下文预算

- `RedisCachedChatMemoryStore` 改为 Cache Aside：读先 Redis、未命中回源 MySQL 并回填；写先 MySQL、成功后删除缓存而不是覆盖写，避免并发旧值回填。
- 熔断状态机：`CLOSED → 连续失败达到阈值 → OPEN → 冷却后 HALF_OPEN 单探测 → 成功恢复 CLOSED / 失败重新 OPEN`；OPEN 期间不访问 Redis，直接降级 MySQL。
- 失效重试：故障期间待删除缓存 key 进入 `pendingInvalidations`，Redis 恢复后自动补删；同一 `memoryId` 的读/写/删按 key 加锁，避免同会话并发写覆盖。
- 上下文预算：`ContextCompactor` 按中文 1 字 1 token、英文/符号 4 字符 1 token 估算，超过 `3000` token 时保留最近消息并把更早内容压缩为 `【历史对话摘要】` 系统消息，随聊天记忆持久化并在下一轮继续合并。
- 会话历史接口 `GET /api/conversations/{id}/messages`（校验会话归属）返回历史消息，前端切换会话时自动加载。
- 用户偏好持久化：`GET/PUT /api/preferences` 保存回复语言、风格、补充要求，并注入任务 Agent 的系统提示词。
- 性能对比：`RedisCachePerformanceTest` 用 mock 延迟模拟仅 MySQL / Redis 命中 / 未命中回源 / 故障降级，输出平均与 P95 耗时，作为可重复执行的评测脚本（真实压测仍需真实 MySQL/Redis 环境）。

### 1.3 任务同步乐观锁

- `work_task_meta` 保存每个用户的同步版本号；`GET /api/tasks/snapshot` 返回 `{tasks, version}`；`PUT /api/tasks/sync` Body 为 `{tasks, baseVersion}`。
- 同步在事务内 `SELECT ... FOR UPDATE` 锁定版本行；`baseVersion` 与当前版本不一致返回 `409`，前端收到冲突后自动拉取最新快照并提示，避免多设备旧数据覆盖新数据。
- 兼容：`baseVersion` 省略时不校验版本；保留 `TaskService.sync(userId, inputs)` 兼容旧调用。

### 1.4 RAG / Agent 评测体系

- 新增 100 条评测集 `src/main/resources/eval/rag-eval-dataset.json`：知识库事实问答 40、多文档关联 15、知识库外问题 15、联网路由 10、工具调用 10、安全护栏 10。
- `RagEvaluationService` 离线评测路由准确率、护栏通过率、检索 `Recall@5`、`MRR`、平均检索耗时、`P95`；可选注入 `AnswerProvider` 评测回答命中率与回答延迟；支持 `topK=3` 与 `topK=5` 对比。
- 接口（需登录）：`GET /api/eval/rag/dataset`、`POST /api/eval/rag/run?topK=5`、`POST /api/eval/rag/compare`。

### 1.5 Docker 部署与可观测性

- 新增 `Dockerfile`（多阶段构建 Maven + Temurin 21 JRE）与 `.dockerignore`；`docker-compose.yml` 增加 `app` 服务、MySQL/Redis 健康检查与依赖顺序、RAG 数据卷。
- 新增公开只读端点：`GET /api/health`（MySQL 连通性 + Redis 熔断状态）、`GET /api/metrics`（Prometheus 文本格式：AI 请求数、错误数、限流数、活跃 SSE 流、耗时累计与完成数）。
- 链路追踪沿用 `TraceIdFilter`：每个请求生成/透传 `X-Trace-Id`，写入日志 MDC 并在响应头返回。

### 2. 工作台任务后端

- 新增 `app_user`、`work_task`、`rag_document` 表（`schema.sql` 启动自动创建）。
- `GET /api/tasks`、`POST /api/tasks`、`PUT /api/tasks/{id}`、`DELETE /api/tasks/{id}`、`PUT /api/tasks/sync`。
- 所有查询都带 `user_id` 条件，不同账号数据完全隔离；`sync` 在事务内替换当前用户任务，前端本地修改后防抖同步，离线时自动降级为本地保存。
- 工作台前端（`/workbench/index.html`）已接入登录/注册弹窗、云端同步状态、账号绑定 AI 助手。

### 3. 用户级知识库、增量索引与持久化

- `rag_document` 增加 `user_id / content_hash / version`；所有文档列表、上传、删除、重建接口都只操作当前登录用户的文档，游客返回 403。
- 每个用户独立 `InMemoryEmbeddingStore` 与持久化文件 `data/rag/user-<userId>.json`，检索通过 `UserScopedContentRetriever` 从会话 id 反查所属用户，只在该用户索引中检索并附加 `user_id` 元数据过滤。
- 新增文档只对当前文档切分/向量化并追加片段，不再全量重建；删除按 `document_id` 元数据过滤移除片段；`content_hash` 做同用户内容去重；向量化失败自动回滚数据库文档与片段。
- 片段元数据包含 `user_id / document_id / chunk_id / source / version / content_hash / file_name`。
- 管理接口（仅正式登录用户）：
  - `GET /api/rag/status`、`GET /api/rag/documents`
  - `POST /api/rag/documents`（JSON：`title` / `content` / `source`）
  - `POST /api/rag/documents/upload`（multipart：`file` / 可选 `title`，最大 5MB）
  - `DELETE /api/rag/documents/{id}`、`POST /api/rag/reindex`

### 4. 测试与 CI

- 离线可运行测试（16 个测试类）：`JwtServiceTest`、`PasswordHasherTest`、`AuthServiceTest`、`TaskServiceTest`、`RagIndexServiceTest`、`AuthTaskApiTest`、`AiApiControllerTest`、`StreamingRedactorTest`、`AiRateLimiterTest`、`SafeOutputGuardrailTest`、`RedisCachedChatMemoryStoreTest`、`ContextCompactorTest`、`AgentActionServiceTest`、`TaskAgentToolsTest`、`RagEvaluationServiceTest`、`RedisCachePerformanceTest`，覆盖 JWT/游客令牌、任务隔离与乐观锁、RAG 用户隔离/增量/去重/回滚、会话归属、流式脱敏、限流、Agent 确认/幂等/审计、三态熔断/恢复/失效重试、上下文压缩、100 条评测集指标与性能对比脚本。
- GitHub Actions 工作流 `.github/workflows/ci.yml` 自动运行上述离线测试并打包，不依赖 MySQL / Redis / DashScope 密钥。
- 本地可用 `docker compose up -d` 启动 MySQL 8.4 + Redis 7。

---

## API 一览

| 方法 | 路径 | 鉴权 | 说明 |
|---|---|---|---|
| `POST` | `/api/auth/register` | 公开 | 注册并返回 JWT |
| `POST` | `/api/auth/login` | 公开 | 登录并返回 JWT |
| `POST` | `/api/auth/guest` | 公开 | 签发游客 JWT 与 guestId |
| `GET` | `/api/auth/me` | Bearer | 当前用户信息 |
| `GET` | `/api/conversations` | Bearer（含游客） | 当前用户/游客的会话列表 |
| `POST` | `/api/conversations` | Bearer（含游客） | 新建会话 |
| `PATCH` | `/api/conversations/{id}` | Bearer（含游客） | 重命名会话（校验归属） |
| `DELETE` | `/api/conversations/{id}` | Bearer（含游客） | 删除会话（校验归属） |
| `POST` | `/api/ai/chat` | Bearer（含游客） | 统一 SSE 流式对话，Body `{conversationId,message}`，含护栏/增量脱敏/限流 |
| `GET` | `/api/tasks` | Bearer | 当前用户任务列表 |
| `POST` | `/api/tasks` | Bearer | 新建任务 |
| `PUT` | `/api/tasks/{id}` | Bearer | 更新任务 |
| `DELETE` | `/api/tasks/{id}` | Bearer | 删除任务 |
| `PUT` | `/api/tasks/sync` | Bearer | 全量同步工作台任务 |
| `GET` | `/api/rag/status` | Bearer | RAG 索引状态 |
| `GET` | `/api/rag/documents` | Bearer | 文档列表 |
| `POST` | `/api/rag/documents` | Bearer | 新增文档并重建索引 |
| `POST` | `/api/rag/documents/upload` | Bearer | 上传文档并重建索引 |
| `DELETE` | `/api/rag/documents/{id}` | Bearer | 删除文档并重建索引 |
| `POST` | `/api/rag/reindex` | Bearer | 手动重建索引 |
| `GET` | `/ai/chat` | 已下线 | 返回 410，请使用 `POST /api/ai/chat` |
| `POST` | `/api/chat` | Bearer | 普通对话 |
| `POST` | `/api/rag` | Bearer | 基于本地文档的 RAG 问答 |
| `POST` | `/api/tools` | Bearer | Tool Calling / 章节查询 |
| `POST` | `/api/websearch` | Bearer | 联网搜索 |

---

## 测试

- 全量测试 `./mvnw test`：**78 passed / 0 failed / 0 skipped**（26 个测试类，2026-12-24 本机复测），覆盖普通对话、RAG、工具调用、MCP、联网搜索、会话记忆、护栏、评测器、Redis 缓存与 Spring 上下文（部分依赖真实 DashScope/MySQL/Redis 环境）。
- `RedisCachePerformanceTest` 在 mock 延迟下做 120 轮对照：仅 MySQL 平均 2286.1μs / P95 3236μs，Redis 命中平均 620.1μs / P95 421μs，未命中回源 2396.3μs，故障降级 2261.8μs。这是可重复的模拟对照脚本，不等同于真实 MySQL/Redis 压测。
- 新增的鉴权 / 任务 / RAG 持久化 / SSE 护栏测试完全离线可跑，CI 中执行：
  ```bash
  ./mvnw -B test -Dtest=JwtServiceTest,PasswordHasherTest,AuthServiceTest,TaskServiceTest,RagIndexServiceTest,AuthTaskApiTest,AiApiControllerTest,SafeOutputGuardrailTest,RedisCachedChatMemoryStoreTest
  ```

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

- **向量索引为本地文件持久化**：默认使用 `InMemoryEmbeddingStore` + `data/rag/embedding-store.json` 落盘，单机可用、重启免重建；多实例部署时可平滑替换为 pgvector / Milvus 等共享向量库（`RagIndexService` 已封装重建与持久化边界）。
- **Redis 缓存需显式开启**：`app.memory.redis-enabled` 默认 `false`（环境变量 `REDIS_ENABLED=true` 开启）；未部署 Redis 时走纯 MySQL，开启后异常会自动熔断降级。
- **旧版 `/ai/chat` 已下线**：原始 `index.html` / `chat.html` 已迁移为“自动申请游客 JWT + 自动创建会话 + `POST /api/ai/chat` 流式读取”，不再调用旧接口。
- **向量库仍为本地文件持久化**：尚未接入 pgvector / Qdrant 等外部向量数据库；已实现按用户隔离、增量索引、内容哈希去重与片段级删除。尚未实现异步索引任务、混合检索与 Rerank。
- **评测范围**：已建立 100 条数据集并实现路由/护栏/检索指标与 topK 对比；混合检索、Rerank 实验对比与真实模型回答评测需要接入真实 DashScope 后运行，未在本机离线环境伪造结果。
- **性能测试**：`RedisCachePerformanceTest` 是基于 mock 延迟的可重复脚本，不等同于真实 MySQL/Redis 压测；`docker compose` 已配置但本机未实际执行镜像构建。
- **前端模块化**：工作台已拆分为 `workbench-core.js`（存储/转义）、`workbench-auth.js`（认证/游客/同步/多会话）、`workbench-markdown.js`（Markdown/SSE 解析）、`app.js`（看板与 UI 编排）；尚未迁移到 Vite/TypeScript 构建链。
- **Agent 确认交互**：确认/拒绝通过对话中调用 `confirmAction/rejectAction` 或 REST `/api/agent/actions/{id}/confirm|reject` 完成，尚未在 AI 抽屉中增加待确认操作卡片 UI。
- **用户偏好 UI**：已提供 `/api/preferences` 接口并注入系统提示词，尚未在工作台设置面板增加偏好表单。
- **评测的回答层默认用桩**：真实模型评测需注入自己的 `AnswerProvider`，避免常规测试产生外网调用与费用。
- **RAG 上传文档目前为全局知识库**：未按用户隔离，适合个人/团队共享资料；多租户场景需在 `rag_document` 增加 `user_id` 并在检索时过滤。

---

## 技术栈

Spring Boot 3.5 · Java 21 · LangChain4j 1.17.2 · DashScope(通义千问 qwen-max / text-embedding-v4) · MySQL · Spring JDBC · Redis(可选) · MCP · SSE · JUnit
