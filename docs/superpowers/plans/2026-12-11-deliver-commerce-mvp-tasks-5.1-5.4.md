# 第 5 组七节点经营问数实施计划

> **For agentic workers:** Use superpowers:executing-plans in the new chat. Steps use checkbox (`- [x]`) syntax for tracking. The user's explicit instruction narrows strict RED→GREEN TDD to core or complex behavior; other steps need focused verification but need not first fail.

**Goal:** 在现有单体商城中完成七节点经营问数 Graph、权限隔离、多轮会话与页面，并以真实模型和 Milvus 验证中文问法。

**Architecture:** `StateGraph` 编排七个明确节点，条件边决定查数或直接组装答案。MySQL 经 MyBatis 保存会话、轮次与快照；精确知识从发布快照读取，语义召回走已有 Milvus 集成；查询复用 `AnalyticsService.queryAtVersion`，每轮固定版本。模型仅输出候选意图，Java 验证可执行参数。

**Tech Stack:** JDK 21、Spring Boot 4.1.3、MyBatis Starter 4.0.0、Spring AI Alibaba Graph 2.0.3.0、Spring AI 2.0.3、MySQL 8.4、Milvus 2.6.23、Vue 3.5、TypeScript 5.9、Jest、Playwright。

**Spec:** [Agent 规格](../../../openspec/changes/deliver-commerce-mvp/specs/analytics-agent/spec.md) · [发布规格](../../../openspec/changes/deliver-commerce-mvp/specs/analytics-knowledge-release/spec.md) · [设计](../../../openspec/changes/deliver-commerce-mvp/design.md) · [AGT 测试计划](../../mvp-test-plan.md#5-七个-graph-节点与会话) · [根目录规范](../../../AGENTS.md)。Graph 用法参考 `D:/git project/DataAgent/data-agent-management/src/main/java/com/alibaba/cloud/ai/dataagent/config/DataAgentConfiguration.java`，只借鉴 API 与编排思路，不复制其通用 NL2SQL 工作流。

## 全局约束与接手基线

- 首先检查 Git 状态。计划编写时位于 `codex/package-boundaries`，HEAD `419a667`，已有一批**未提交**的后端分包调整和修改过的 `AGENTS.md`；它们属于现有工作区状态，接手时应核对并保留，不能以旧版平铺 `service` 路径覆盖。若已完成或发生变化，以实际文件为准。
- 在新聊天先读取当前根目录 `AGENTS.md` 并运行已有架构测试；新增业务服务放 `service/agent`，模型与 Milvus 访问放 `integration`，纯校验放 `domain/rule/agent`，MyBatis 放 `mapper`，Controller 只依赖 Service。Graph 配置放 `config`，避免现有 ArchUnit 层级和环依赖违规。
- `StateGraph` 的七节点必须是真实编译并运行的图，而非手写顺序调用。节点依次为加载上下文、召回经营知识、解析意图、校验与路由、执行查询（按条件跳过）、组装答案、保存本轮；所有正常/澄清/缺数据/失败分支都到保存本轮。
- 后台权限与会话所有权在模型、Milvus、共享查询之前检查。模型生成的字段、指标、时间和筛选只能作为候选，不生成自由 SQL；所有数据库操作统一由 MyBatis Mapper 执行。
- 结果金额用 `BigDecimal`，区间为北京时间解释的半开范围；同轮规则版本固定，成功轮次更新确认条件，澄清保存待补参数，失败保留重试输入/参数且不得污染已确认条件。空交易结果为成功的 0，缺少转化率数据为缺数据。
- 本组只实现 Graph 和试问，候选激活与跨发布一轮一致性最终验收在 6.1；不能让普通运营用尚未生效的候选版查询。管理员试问候选必须走单独授权入口。
- **TDD 范围遵从用户本轮指令：** 对 Graph 条件边与状态合并、版本和权限隔离、RAG 降级、失败重试、快照一致性执行 RED→GREEN；常规 DTO、页面排版、配置和简单映射直接实现后运行相应测试。每项任务结束做有针对性的验证，第 5 组验收再跑受影响回归。
- 真实模型和 Embedding 需要外部端点、模型名称及凭据。先完成可用模型替身与真实 Milvus 的确定性测试；5.4 的真实模型验收必须实际运行并记录模型 ID、维度、知识版本和结果。若凭据不可得，不得把 5.4 或整组标为完成。

## 文件与接口边界

- `backend/pom.xml` 增加已确定版本的 Graph 与 ChatClient 依赖；`config/AgentGraphConfiguration.java` 注册七节点及条件边。
- `service/agent/` 放 `AgentConversationService`、七个单一职责 `*Service` 节点、`AgentKnowledgeService`；`domain/dto/agent/` 放本轮状态、解析候选、请求，`domain/vo/agent/` 放会话、轮次、答案与证据；`domain/rule/agent/` 放纯条件合并与路由校验。
- `integration/chat/` 放模型调用边界及测试替身，`integration/vector/KnowledgeVectorIndex.java` 复用现有检索；`mapper/AgentConversationMapper.java` 管持久化，`mapper/KnowledgeMapper.java` 增加发布版知识的精确读取；`db/migration/V008__agent_conversations.sql` 建会话和轮次表，明确索引、归属和版本。
- `controller/AgentConversationController.java` 提供 `/api/admin/agent/conversations` 创建/列表/详情、`/{id}/turns` 提问、`/{id}/turns/{turnId}/retry` 重试；必要的管理员候选试问单设 `/api/admin/knowledge/builds/{version}/trial`。HTTP 契约在任务 5.1 定型后各任务复用。
- `frontend/admin/AgentScreen.vue`、`frontend/shared/agent-client.ts` 提供提问、追问、状态、引用、图表与授权明细；`AnalyticsScreen.vue` 增加带**实际起止时刻**的看板跳转，`AdminScreen.vue` 增加运营与管理员可见入口。

## Review Focus

- 未授权或访问他人会话时，应在模型、Milvus 和经营查询之前拒绝；测试注入调用计数断言均为 0。
- 旧轮结果和本轮固定版本不能被新发布、后续追问或日期滚动改写；测试用两版规则与固定时钟核对快照。
- 歧义、无数据、向量超时、模型超时和数据库超时应分别落入正确分支，不能把失败伪装成 0；每个分支断言状态、查询次数和审计。
- 恢复澄清只覆盖被确认的字段，失败重试沿用原输入与条件；用两轮交错提问和重复重试断言隔离与幂等。
- 候选知识不得在运营正常问数中泄漏；试问仅管理员可用，检索同时约束版本、类型、模型标识与现有索引状态。

<!-- openspec-task: 5.1 -->
### Task 1: 加载上下文、知识召回、结构化解析与 Graph 骨架

**接口与状态:** `AgentConversationService.start(AgentStartRequest)` 创建当前用户会话，`ask(long conversationId, AgentTurnRequest)` 运行 Graph；`AgentRunState` 持有 `conversationId`、`runId`、`ownerId`、`releaseVersion`、`question`、已确认条件、待澄清字段、召回证据、解析候选、路由状态及答案。该状态是每轮的独立普通类；MySQL 只保存必要的会话摘要。模型边界的 `parse(question, confirmed, evidence)` 返回类型化 `AgentIntentCandidate`，不返回 SQL。

- [x] 在新聊天核对分包改动、编译基线与 `AGENTS.md`；确定 Graph 2.0.3.0 在项目所用依赖中的实际 API，记录已锁定的坐标和方法，不照抄参考仓库 1.x 签名。
- [x] **TDD：** 写真实编译 Graph 的单元测试，先观察缺少七节点/边；覆盖看板筛选只在创建时继承、普通新会话为空、追问复用已确认条件、每轮取得活跃版本且候选不可用于普通会话。再实现 `StateGraph`、状态键策略和前三节点。
- [x] 精确别名从 `knowledge_release_entries` 按固定版本、类型与规范化问题读取；向量检索复用 `KnowledgeVectorIndex`，返回条目 ID、类型、来源与版本；不直接把模型/向量结果当成执行许可。增加有界检索与发布版索引可用性处理。V1 的初始向量如何就绪须在此任务定型并在 5.4 复用，避免只在测试环境临时插入不可复现数据。
- [x] 模型替身返回查数、解释、比较、澄清和未知指标的结构化候选；实现解析节点的超时/格式错误状态。用真实 Milvus 测试版本与类型过滤、精确别名和近义问法，测试向量需显式标注为替身。输出记录 `AGT-02/03/08` 的基础召回证据。
- [x] 验证：`backend/mvnw.cmd -f backend/pom.xml test`（JDK 21）中的 Graph/知识/架构测试及隔离 Compose 中的 Milvus 检索用例通过；保存变更检查点。

<!-- openspec-task: 5.2 -->
### Task 2: 校验路由、共享查询与答案组装

**接口:** `RouteDecision` 限定 `QUERY`、`EXPLAIN`、`CLARIFY`、`MISSING_DATA`、`RETRYABLE_FAILURE`；只允许 `QUERY` 从第 4 节点进入 `ExecuteQueryService`，其余直接进入 `ComposeAnswerService`。查询节点将已确认的 `AnalyticsQuery` 和本轮 `releaseVersion` 传给 `AnalyticsService.queryAtVersion`，组装节点返回数值、图表数据、实际时刻、规则版本、来源证据和明细参数；解释分支不调用交易查询。

- [x] **TDD：** 在真实 Graph 上先写各条件边的失败用例：`AGT-01` 本周家居实付及上周同期、`AGT-04` 退款字段解释、`AGT-05` 销售额歧义、`AGT-06` 缺访问数据、`AGT-07` 空区间成功、`AGT-08` Milvus 超时的精确别名降级、`AGT-09` 模型/数据库失败，以及 `AUTH-03` 的零下游调用。断言路径及查询次数，不依赖答案措辞。
- [x] 在 `domain/rule/agent` 实现白名单、时间与覆盖项合并；口径解释从同版规则与 `FIELD_DEFINITION`/`METRIC_DEFINITION` 取证。指标与字段未知、非法日期、越权筛选进入澄清或显式错误；转换率等无所需数据进入 `MISSING_DATA`。
- [x] 执行查询严格复用共享服务，比较的两个区间固定同版；组装对 0、null 比率、错误状态给出不同语义。图表和明细参数从同一个查询快照组装，明细在打开时仍经现有鉴权。
- [x] 验证 Graph 路由测试和已有 MET 回归；检查 SQL 都在 Mapper 且参数绑定、模型结果无法引入物理列名或自由 SQL。保存变更检查点。

<!-- openspec-task: 5.3 -->
### Task 3: 保存本轮、多轮 API 与后台问数页面

**接口:** 会话保存 owner、初始看板条件与确认条件；轮次保存独立 `runId`、输入、实际查询区间、使用的版本、状态、耗时、证据 ID、结构化参数、答案及图表 JSON 快照、待补字段和重试参数。详情读取只反序列化历史快照；重试对原失败轮建立新轮次，携带原条件并关联原轮 ID，不覆盖原记录。

- [x] 为 `V008__agent_conversations.sql`、`AgentConversationMapper`、VO/DTO 和控制器实现会话创建、列表、详情、提问与重试；同一会话串行写入或以版本条件更新，避免并发追问互相覆盖。服务入口与 HTTP 层均验证运营/管理员身份和会话归属。
- [x] **TDD：** 用真实 MySQL 的隔离集成测试先复现再实现 `AGT-05/09/10`：澄清只补指标、失败不污染确认条件、重试沿原条件且原轮保留、重复重试不重复更新状态、查询/澄清/失败都有审计；顾客和运营 B 访问运营 A 的会话都在模型/查询前 403。
- [x] 建 `AgentScreen.vue` 与共享客户端；从看板带入已返回的 `range.start/end` 与筛选，从普通入口开空会话；展示条件、规则版本、证据、状态、可重试入口、数值/趋势及授权明细。页面和简单映射直接实现后做 Jest/Playwright 验证，不要求逐项先写失败测试。
- [x] 验证 `AGT-02/03/05/09/10` 浏览器流程、历史刷新后快照不变、后端权限测试、ArchUnit 和前端构建。保存变更检查点。

<!-- openspec-task: 5.4 -->
### Task 4: 真实问答模型、Embedding 与中文问法验收

**接口:** 生产 `integration/chat` 通过 Spring AI `ChatClient` 生成 `AgentIntentCandidate`，配置问答模型端点、模型名、密钥和独立超时/并发上限；沿用第 4 组远程 Embedding 配置和按模型隔离的 Milvus 集合。测试模型替身保留为显式 profile。管理员候选试问可指定已 INDEXED 候选用于发布前检查，普通问数只读生效版。

- [x] 按已验证兼容版本添加 ChatClient 模型适配与配置说明，密钥只由环境注入；语义模型和 Embedding 分别设置超时。模型输出经类型化转换和 Java 白名单校验；格式错误、超时、限流记录可重试结果，不泄露原始响应或凭据。
- [x] 为 V1 生效知识建立可复现的向量就绪流程，并与候选版共用 `KnowledgeVectorIndex` 的版本、类型和模型过滤；确认重启后仍可检索、候选仍不进入普通问数。管理员候选试问展示召回条目、解析参数、路由及同版试算。
- [x] 在隔离真实 Milvus 上使用**真实**问答模型和 Embedding，至少运行中文别名、字段口径近义问法及一条多轮续问，核对知识 ID/版本、解析条件和手算金额；记录模型名、Embedding 模型/维度、Milvus 镜像及发布版本。模型替身的通过结果不能代替此项。
- [x] 运行 JDK 21 Maven 测试、前端 Jest/构建、Playwright、AGT-01–10、AUTH-03 和受影响的商城/MET/CFG 回归；执行 `openspec validate deliver-commerce-mvp --strict`。独立审查核心安全和版本一致性问题。仅逐项验收通过后勾选本计划对应步骤，再同步 `openspec/changes/deliver-commerce-mvp/tasks.md` 的 5.1–5.4；未跑通真实模型则保持 5.4 未完成并说明阻塞。

## 交接说明

新聊天接手本计划后先核对工作区未提交的分包调整是否仍在进行，避免与其他聊天同时改同一批文件；必要时建立隔离 worktree 并完整保留当前工作树快照。执行中按用户要求节省额度：复杂行为做 TDD，常规代码做针对性验证，最终验收按实际证据更新任务状态。

## 2026-12-11 执行结果

- 5.1、5.2、5.3 完成；5.4 配置适配、生效版索引准备、管理员候选试问及确定性回归完成，真实外部模型验收未完成。
- JDK 21.0.13.1+2：`backend/mvnw.cmd -f backend/pom.xml test package`，启用 `COMMERCE_AGENT_IT=true`，60/60 通过（含 5 项真实 MySQL/Milvus 集成测试）；ArchUnit 8/8。
- `pnpm --dir frontend test`：4/4；`pnpm --dir frontend build`：两端构建通过。
- Chrome Playwright：agent、analytics、knowledge、trade 四个文件共 11/11 通过。首个综合运行早于容器就绪而连接失败，等待健康后整套重跑通过，未放宽断言。
- 隔离 `commerce-dataagent-task5-test`：auth、trade、analytics、knowledge smoke 全部通过，覆盖 SHOP-01–08、MET-01–07、CFG-01–05，以及真实 Milvus 的候选快照、版本/类型过滤、停用隔离、失败与重试。AGT-08 真实暂停 Milvus 后仅唯一精确别名降级成功。
- `openspec validate deliver-commerce-mvp --strict` 通过。独立只读审查发现 3 处问题，均已回归复现并修复：待补指标绕过、当前模型索引身份选择、共享成功事件字段释义。无遗留审查项。
- 严格 TDD 聚焦核心/复杂行为，DTO、页面、配置通过针对性验证；检查点与执行账本保存在 `.superpowers/sdd/2026-12-11-deliver-commerce-mvp-tasks-5.1-5.4/`。
- 使用显式 `agent-model-test` 和 `knowledge-index-test`；Embedding `test-hash-v1`，64 维；Milvus `v2.6.23`；V1 及独立 K-* 候选。**这些是测试替身证据，不是 5.4 的真实模型验收。**
- 缺少问答和 Embedding 的端点、模型名和密钥，5.4 保持未完成。当前 6.1–6.3 未实施。未混入已有分包调整提交，分支 `codex/agent-graph` 保留，未推送/合并。
- 运行配置、接口、验收矩阵及补齐真实模型的步骤：[agent-validation.md](../../agent-validation.md)。

## 2026-12-11 真实模型验收补充

- 问答 `deepseek-flash`（DeepSeek OpenAI 兼容接口）；本机 Ollama `qwen3-embedding:0.6b`、1024 维；Milvus `milvusdb/milvus:v2.6.23`，生效知识 V1，真实模型和真实向量调用。
- 中文别名“2026-12-09 的付款金额是多少？”精确命中 `00000000-0000-0000-0000-000000000002`，得到 ¥318、1 笔、3 件；实际区间 `2026-12-08T16:00:00Z` 至 `2026-12-09T16:00:00Z`。
- 续问“只看家居，按天展开”沿用日期与实付指标，分类 ID 1、DAY 分组，得到 ¥258、2 件；退款时间近义问法返回 EXPLAIN，Milvus 引用同版字段 `00000000-0000-0000-0000-000000000006`。
- 真模型验收首次发现 DeepSeek 默认思考输出消耗完 1200 token 导致正文为空；针对官方 API 关闭思考模式，补充回归测试后真实调用通过。`scripts/agent-live-acceptance.ps1` 为隔离环境的可复现验收脚本，结构化结果留在本地忽略目录。
- JDK 21 Maven 全量 61/61（含真实 MySQL/Milvus 5 项）在全新隔离数据库通过。首次与真模型样本并行导致金额冲突，之后发现原测试库保留商城付款；全新隔离服务串行重跑通过，原数据未删除并已恢复。OpenSpec 5.4 可勾选；6.1–6.3 仍未完成。
- Ollama 原安装缺少运行库，官方 0.35.1 Windows 包经 SHA-256 校验后解压至 `D:/codex-tools/ollama-repair-0.35.1/runtime` 并监听本机回环，复用原模型缓存。后端采用本机运行以访问本机 Ollama。
