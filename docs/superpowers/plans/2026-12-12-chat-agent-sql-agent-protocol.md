# ChatAgent 与 SqlAgent 统一对话及结构化协议 Implementation Plan

> **For agentic workers:** 使用 executing-plans，由当前主智能体在当前会话顺序开发、验证和自查。仅在 `D:/git project/CommerceDataAgent` 执行，不创建 worktree、不分派子智能体。此文件是实施计划，生成计划不代表开始实施。

**Goal:** 以 ChatAgent 作为唯一会话入口，通过结构化任务调用 SqlAgent，统一生成查询 SQL，并支持仅 SQL、仅结果及二者同时返回。

**Architecture:** Spring AI Alibaba Graph 编排 ChatAgent 的意图、分流、委派、校验、执行和回复。SqlAgent 有独立的提示词、模型输入输出协议及 RAG 上下文，通过主图节点同步调用，不建立子图；SqlAgent 不持有数据库执行权限。服务端确定性规则决定查询权限、输出偏好和 SQL 是否可执行。

**Tech Stack:** 沿用当前 `backend/pom.xml`：JDK 21、Spring Boot 4.1.3、Spring AI Alibaba Graph 2.0.3.0、Spring AI 2.0.3、MyBatis starter 4.0.0、JSQLParser 5.3；沿用 MySQL、Milvus 及 Vue/TypeScript/Jest/Playwright，不升级依赖。

**Spec:** [unify-chat-sql-agents 提案](../../../openspec/changes/unify-chat-sql-agents/proposal.md)、[设计](../../../openspec/changes/unify-chat-sql-agents/design.md)、[对话规格](../../../openspec/changes/unify-chat-sql-agents/specs/analytics-agent/spec.md)、[SQL生成规格](../../../openspec/changes/unify-chat-sql-agents/specs/sql-agent-generation/spec.md) 和 [任务清单](../../../openspec/changes/unify-chat-sql-agents/tasks.md)。下节保留会话已确认设计；现有主规格及交易/SQL设计文档为兼容基线。

**OpenSpec 状态:** 已创建 `unify-chat-sql-agents`，Task 1–7 映射其 tasks.md 的1.1–7.1，标题前注释用于关联。原 deliver-commerce-mvp 已归档，preserve-admin-workspace-state 不承接本次 Agent 工作。实施以新变更规格差异验收，不重开旧MVP任务。

## 已确认的设计与边界

- ChatAgent 唯一入口，识别普通聊天、业务询问、明确生成 SQL。业务询问再分为口径解释和数据查询；普通聊天不召回数据库目录，不调用 SqlAgent 或查询执行器。
- 所有 Agent 数据查询，包括“本周实付金额是多少”，均通过 SqlAgent 生成 SQL，不再回退固定指标查询。看板自身继续使用共享指标服务。
- SqlAgent 是被委派的专业 Agent：独立角色提示、结构化任务、模型调用和结构化结果；不是将当前 `SqlAgentService` 改名。内部顺序进行同版知识/目录召回及生成，不单独构建子图，也不自行执行 SQL。
- RAG 使用同版指标、业务别名、问法、字段口径及授权 SQL 目录；沿用 Milvus 发布、候选试问和版本隔离。不增加 SOP 上传或文档问答。
- 输入框下提供两个互斥单选项“仅生成 SQL”“仅返回查询结果”，初始均未选；提供“恢复默认”按钮解除选择。偏好只影响数据/SQL任务，不把普通聊天强制变成查询。
- 优先级：界面显式选择 > 本轮文字明确的输出要求 > 默认 SQL 和结果均返回。明确要求生成 SQL 时默认只生成；“只返回数据”等明确文字默认只返回结果。文本冲突且无界面选择时澄清。
- 仅生成 SQL 仍须通过语法、表列权限、参数和指标口径校验，但不执行查询。仅结果内部生成并执行 SQL，响应不返回 SQL/绑定参数，内部审计仍保存。
- 用户授权的是计划；本文所有实施复选框初始未完成。核心/复杂逻辑采用 TDD，常规 DTO、配置、UI 直接实现后针对性验证。

## Global Constraints

- 遵守根目录 AGENTS.md：MyBatis、构造器注入、显式 Java 类型、中文核心契约注释、Lombok 数据对象，包职责不变。访问模型、Milvus 等外部系统放 integration；服务编排按 agent/sql 分包。
- 不增加分布式 Agent 服务、并行 Agent、自治循环、自动修复或自动重试，不因多 Agent 命名新增框架依赖。
- 保留独立只读执行器、AST 和发布指标证明；业务持久化使用 Mapper，不新增 JdbcTemplate 业务操作。既有受控只读执行器不在本次迁移为任意动态 Mapper 的范围内。
- 身份和会话归属先于模型/检索/查询校验。主图决定可执行性，模型输出、RAG 文本及用户 SQL 不授予权限。
- 普通新轮固定当前生效规则、目录和 asOf；新规则下重新计算，历史只读原快照。候选试问固定候选版且不推进正式会话。
- 远程调用在事务外；短事务保存轮次、条件及审计。保留现有同会话执行权、重试幂等和总耗时/行数/列数限制，不重置各 Agent 的总预算。
- 当前已有 AGENTS.md、README.md、compose.yaml 未提交修改，实施前重读状态，保留既有改动，提交只包含本任务文件或明确属于本任务的片段。
- 原七节点属于旧设计，本次允许调整节点顺序和数量；不可为了凑七节点而在意图识别前召回，或在单节点中隐藏全部分支。

## 协议和状态契约（本计划的实现决策）

### 外部请求和输出选项

扩展 `AgentTurnRequest`：`question`、可空 `Boolean returnSql`、可空 `Boolean returnQueryResult`。前端每轮发送，不在创建会话时固定模式。

| 请求字段 | 含义 | 结果 |
| --- | --- | --- |
| 两字段省略或均 null | AUTO；保留未选择这一事实 | 依据文字决定；无明确要求时 true/true |
| true / false | 界面仅 SQL | 展示校验后 SQL 和参数说明；零查询执行 |
| false / true | 界面仅结果 | 执行并展示结果；响应不含 SQL/绑定参数 |
| true / true | 显式要求两者，允许 API 使用 | 同时返回 SQL 和实际结果 |
| false / false，或仅一字段非 null | 无效请求 | HTTP 400，模型和查询调用均为零 |

未选择时不能由前端补成 true/true，否则会丢失文字覆盖默认的能力。有效 `OutputPreference` 使用非空 boolean，并记录来源 `UI/TEXT/DEFAULT/PENDING`。界面字段不得传入模型当作可修改的权限。

### Agent 间协议

以下普通 DTO/枚举位于 `domain/dto/agent`、`domain/dto/sql`；每个输入输出有 `protocolVersion = 1`。枚举、必需字段和按分支互斥字段由 Java 校验，不以 DTO 反序列化成功作为通过。

- `ChatIntentResult`：`intent(CHAT/BUSINESS/SQL_GENERATION)`、`action(CHAT/EXPLAIN/QUERY/GENERATE_SQL/CLARIFY)`、`textOutputPreference(AUTO/SQL_ONLY/RESULT_ONLY/BOTH/CONFLICT)`、`question`、`conditionPatch`、`missingFields`。conditionPatch 用类型化值及显式 `changedFields/clearedFields` 表达覆盖和移除，不能用自由文本 context 代替。
- `ChatContext`：有界角色消息、已确认条件、待澄清任务；旧 `AgentConditions` 能表达的指标/区间/品类/SKU/比较/分组继续复用。额外业务筛选用 `SqlTaskFilter`（授权字段标识、受限操作 EQ/IN/GE/LT、类型和值列表）表达，不接受任意 SQL 片段；字段和类型必须经目录验证。
- `SqlAgentTask`：`protocolVersion/runId/question`、规范化业务目标、结构化条件、`releaseVersion/schemaVersion/asOf`、剩余预算、授权目录边界；不含数据库凭据和执行工具。生成 Agent 只接收任务所需的有界历史，不自己查会话表。
- `SqlAgentResult`：`status(READY/CLARIFY/MISSING_DATA/FAILURE)`、`candidate`（复用并加强现有 SqlCandidate/SqlMetricCheck）、`missingFields`、`evidence`、`failureCode`。READY 必须有 SQL 和类型化参数；非 READY 不得携带待执行 SQL。
- `SqlCandidate` 参数改为类型化候选参数（STRING/LONG/DECIMAL/INSTANT/BOOLEAN/NULL），服务端转换为绑定值；时间按 Asia/Shanghai 解释后转 UTC 半开区间，禁止字符串拼接值。条件及校验要求统一使用任务字段，停止用原始问句 regex 推断应有指标。
- 普通聊天回复模型、Chat 意图模型和 SQL 模型分别有独立提示词及明确方法；可复用同一供应商、凭据和模型配置。生成结果不携带执行权。

模型适配器需要完整输入字段和输出 schema/字段约束。实际支持严格 JSON Schema 的供应商使用其结构化输出能力；不支持时使用现有转换器加完整 Java 校验。均须处理未知版本、非法枚举、缺字段、错误参数类型及截断输出，格式失败返回受控错误，不用 regex 修补 JSON、不自动重试。不能仅写“只输出 JSON”就视为协议完成。

### 主图与执行边界

```text
loadContext（认证、恢复上下文）
  → recognizeIntent（ChatAgent）
  → resolveTask（校验意图、合并条件、确定输出偏好和固定版本）
      CHAT → composeAnswer
      EXPLAIN → retrieveKnowledge → composeAnswer
      QUERY / GENERATE_SQL → delegateSqlAgent → validateSql
          CLARIFY / MISSING_DATA / FAILURE → composeAnswer
          READY 且 returnQueryResult=false → composeAnswer
          READY 且 returnQueryResult=true → executeQuery → composeAnswer
  → saveTurn → END
```

`resolveTask` 分支校验与 `validateSql` 分开：前者校验结构化业务请求，后者校验候选 AST/权限/口径。`SqlAgentService.generate(SqlAgentTask): SqlAgentResult` 是委派节点唯一入口；其顺序编排 RAG 和模型，不自行查询、保存对话或决定最终输出。确定性 SQL 校验提取到 `SqlValidationService`；执行留在主流程 `ExecuteQueryService` 调用现有只读客户端。

普通聊天不依赖 Milvus、SQL 启用开关或生效知识版本；解释依赖同版知识，SQL 依赖同版目录/规则/知识。查询依赖缺失时不能偷偷切回固定指标链路。SQL 生成只要求元数据/模型可用，不以执行器开关作为唯一门禁，部署是否允许目录访问仍由服务端配置控制。

历史轮次新写 `protocolVersion/intent/action/outputPreference/executionStatus`，将 SQL 生成成功与已执行成功区分，建议新增 `CHAT`、`SQL_GENERATED` 轮次状态，旧状态兼容。仅结果的接口响应及历史投影都隐藏 SQL/参数，内部快照可保留；仅 SQL 的结果、executedAt 为空，不伪造数据或成功执行。

## Review Focus

1. 未选选项与显式 true/true 不能混淆，避免“不要执行”变成查询；Task 1/2 的优先级回归固定行为。
2. 普通聊天中出现“SQL”“订单”等词不直接触发查询，Milvus 不可用仍能聊天；Task 2/4 验证调用次数。
3. 同一会话在聊天、口径解释、查数间切换，不能清空已确认业务条件或把闲聊内容变成筛选；Task 5 验证。
4. 仅结果模式的 SQL 不得通过历史接口、错误信息或解释正文泄露；Task 4/5/6 分层验证。
5. 发布或权限变化发生在委派与执行之间，不能混版或绕过再次鉴权；Task 3/4/7 验证版本和执行拒绝。

## 文件分工

生产 Java 路径以下均相对 `backend/src/main/java/com/commerce/dataagent/`，测试镜像到 `backend/src/test/java/com/commerce/dataagent/`。

| 文件/目录 | 本次职责 |
| --- | --- |
| domain/dto/agent/{AgentTurnRequest,AgentRunState,ChatContext,ChatIntentResult,OutputPreference}.java | 外部请求、主图协议和状态 |
| domain/dto/sql/{SqlAgentTask,SqlAgentResult,SqlTaskFilter,SqlCandidate}.java | 子 Agent 协议与候选；枚举/参数类按实际单类文件拆分 |
| domain/rule/agent/{OutputPreferenceRules,ChatProtocolRules}.java | 偏好优先级和协议合法性 |
| integration/chat/{ChatAgentModel,RemoteChatAgentModel,RemoteSqlIntentModel}.java | 分离 Chat 意图/回复与 SQL 生成的模型边界 |
| service/agent/{RecognizeIntentService,ResolveTaskService,DelegateSqlAgentService}.java | 主图节点与委派 |
| service/sql/{SqlAgentService,SqlValidationService,SqlIndexService}.java | 受控子 Agent、候选校验、同版目录召回 |
| config/AgentGraphConfiguration.java | 真正的主图条件边 |
| service/agent/{AgentConversationService,AgentPersistenceService,LoadContextService,RetrieveKnowledgeService,ExecuteQueryService,ComposeAnswerService,SaveTurnService}.java | 统一会话、历史及保留能力接入 |
| domain/vo/agent/{AgentTurnVO,AgentConversationVO}.java、service/sql/SqlAuditService.java | 返回投影与生成/执行审计区分 |
| frontend/shared/agent-client.ts、frontend/admin/AgentScreen.vue | 单入口、每轮偏好、展示和历史兼容 |

<!-- openspec-task: 1.1 -->
### Task 1: 输出协议、优先级和模型响应校验

**Files:** 上表 DTO、`OutputPreferenceRules.java`、`ChatProtocolRules.java`；新增 `domain/rule/agent/OutputPreferenceRulesTest.java`、`ChatProtocolRulesTest.java`。

**Interfaces:** `OutputPreferenceRules.resolve(AgentTurnRequest request, ChatIntentResult intent, OutputPreference pending): OutputPreference`；`ChatProtocolRules.validate(ChatIntentResult result): void`。pending 只用于同一待澄清任务，优先级为 UI > 本轮明确文字 > pending > DEFAULT。

- [x] 为复杂规则先补失败用例：`autoAndSqlRequestDoNotExecute`、`autoQueryReturnsBoth`、`uiResultOnlyOverridesTextSqlOnly`、`explicitBothOverridesText`、`rejectsPartialAndBothFalseBeforeModel`、`conflictingTextClarifies`。
- [x] 运行 `./backend/mvnw.cmd -f backend/pom.xml '-Dtest=OutputPreferenceRulesTest,ChatProtocolRulesTest' test`，确认因缺少行为失败。
- [x] 实现协议、枚举及 Java 分支校验。明确 CHAT、EXPLAIN 不产生 SqlAgentTask，空任务、未知枚举/版本和非法字段不继续执行。
- [x] 原命令通过；DTO 普通样板可直接实现，不为 getter/setter 添加测试。
- [x] 请求字段拒绝字符串/数字宽松转换，只严格解码本请求协议；同步 docs/implementation-stack.md 的协议字段矩阵。

<!-- openspec-task: 2.1 -->
### Task 2: ChatAgent 意图识别与普通聊天

**Files:** 新建 `integration/chat/ChatAgentModel.java`、`RemoteChatAgentModel.java`；`service/agent/RecognizeIntentService.java`、`ResolveTaskService.java`；新增对应 `integration/chat/RemoteChatAgentModelTest.java`、`service/agent/ChatIntentRoutingTest.java`。

**Interfaces:** `ChatAgentModel.recognize(String question, ChatContext context): ChatIntentResult`；`ChatAgentModel.reply(String question, ChatContext context): String`；节点沿用 `apply(AgentRunState): void`。预算属于本轮上下文，所有模型调用共用总预算。

- [x] 先测“你好”“SQL是什么”“解释退款按哪天算”“本周实付多少”“帮我生成本周实付SQL”分别得到正确 action；“销售额”不明确时澄清，不以 regex 直接判业务。
- [x] 用本地模型 HTTP stub 固定结构化响应，覆盖未知版本、非法枚举、缺字段、文本包裹/截断 JSON 和供应商失败；不调用真实模型作为单元测试。
- [x] 实现独立 ChatAgent 角色及类型化调用；清除旧 `RemoteAgentIntentModel` 在生产主入口的固定指标解析职责，测试替身同步更新，避免两套生产入口并存。
- [x] `./backend/mvnw.cmd -f backend/pom.xml '-Dtest=RemoteChatAgentModelTest,ChatIntentRoutingTest' test` 通过；断言聊天不访问版本库、Milvus 或查询客户端。
- [x] 同步 docs/product-requirements.md 的统一入口与意图边界。

<!-- openspec-task: 3.1 -->
### Task 3: SqlAgent 结构化委派和 RAG

**Files:** `service/sql/SqlAgentService.java`、`SqlValidationService.java`、`SqlIndexService.java`、`integration/chat/{SqlIntentModel,RemoteSqlIntentModel}.java`；新增 `service/sql/SqlAgentServiceTest.java`、`SqlValidationServiceTest.java`、`integration/chat/RemoteSqlIntentModelTest.java`。

**Interfaces:** `SqlAgentService.generate(SqlAgentTask task): SqlAgentResult`；`SqlValidationService.validate(SqlAgentTask task, SqlAgentResult result): ValidatedSql`。`SqlIntentModel` 只接受类型化生成输入，移除任意 `Map<String,Object>` 作为业务协议，模型不访问会话 Mapper。

- [x] TDD 覆盖版本固定、跨版召回剔除、受限表列、缺数据和缺日期澄清、负向语句不误判指标、参数类型非法、已发布指标声明与结构化任务不一致。
- [x] 复用现有知识和目录检索，按召回的授权对象及声明关系补齐目录；去掉 `seedTables` 问句 regex 选表、利润/新老客问句正则门禁及内置词表推导指标。缺数据依赖结构化任务与 coverage/catalog，指标要求来自已解析目标与同版定义。
- [x] 复用 `SqlPolicy` 与 `PublishedMetricPolicy` 做 AST/口径证明；保留合法标识符等格式正则。同版唯一精确别名降级仅在目录已验证、对应规则和必要知识完整时成立；否则明确失败，不猜表列、不全量塞入前30条定义。
- [x] 适配器完整发送协议及 schema 约束，严格转换类型化参数；不从生成输出抽取代码围栏或用 regex 修复格式。SqlAgent 无 ReadOnlyQueryClient、保存对话或独立会话历史依赖。
- [x] `./backend/mvnw.cmd -f backend/pom.xml '-Dtest=SqlAgentServiceTest,SqlValidationServiceTest,RemoteSqlIntentModelTest,SqlPolicyTest,PublishedMetricPolicyTest' test` 通过。
- [x] 同步 docs/implementation-stack.md 的 Agent/RAG 职责和口径校验边界。

<!-- openspec-task: 4.1 -->
### Task 4: 主 Graph 路由、只生成与执行门禁

**Files:** `config/AgentGraphConfiguration.java`、新主图节点、现有节点及 `domain/dto/agent/RouteDecision.java`；修改 `service/agent/AgentGraphTest.java`，新增 `ChatAgentWorkflowTest.java`。

**Interfaces:** 保留 `UnaryOperator<AgentRunState>` 会话调用边界；增加 `intent/action/sqlTask/sqlAgentResult/outputPreference/executionStatus` 类型化状态。主图显式调用子 Agent，SQL 只生成和执行分支可观察且分别验证。

- [x] TDD 先断言所有主图分支路径：CHAT、EXPLAIN、SQL_GENERATED、QUERY、CLARIFY、MISSING_DATA、RETRYABLE_FAILURE，均只保存一次；全部 Agent 数据查询不调用 AnalyticsService 的固定指标执行能力。
- [x] 断言 SQL_ONLY 的 execute 次数为零；RESULT_ONLY 一次生成一次执行且返回不含 SQL；默认查询返回两者；参数/AST/规则拒绝执行次数为零；普通聊天不受 Milvus 和 SQL 开关影响。
- [x] 重编主图条件边，移除生产节点按会话 sqlMode 分流的旧逻辑。执行前复核身份、固定目录及预算；版本发布不修改本轮快照。
- [x] 候选试问走同一主图，指定候选版、权限及隔离历史；SQL 生成可在执行器关闭而授权目录可用时完成，查询则返回受控未启用原因，不转旧指标通道。
- [x] `./backend/mvnw.cmd -f backend/pom.xml '-Dtest=AgentGraphTest,ChatAgentWorkflowTest' test` 通过。
- [x] 同步需求与技术栈文档的主图路径和执行边界。

<!-- openspec-task: 5.1 -->
### Task 5: 多轮状态、历史投影、兼容和审计

**Files:** `AgentConversationService.java`、`AgentPersistenceService.java`、`AgentRunState.java`、VO、`SqlAuditService.java`；相关 Mapper 按需修改；更新 `service/agent/AgentConversationServiceTest.java`、`AgentWorkflowTest.java`，新增 `AgentHistoryProjectionTest.java`。

**Interfaces:** 现有 URL 不变；ask 接收扩展 AgentTurnRequest。新会话不再由 mode 决定流程；旧 METRIC/SQL 字段保留读取兼容，旧历史按旧快照呈现，旧会话的新提问统一走 ChatAgent。已发送的旧 mode 不再决定新轮路由。

- [x] TDD 覆盖“本周家居实付→闲聊→按天展开”的条件继承、“销售额→按实付”的澄清完成、显式清除筛选、切换主题不继承不适用筛选、会话/账号隔离。
- [x] 输出偏好默认只作用本轮；澄清未完成时保留该任务偏好，补充条件沿用，任务完成后清除。当前 UI 或明确文字可覆盖 pending；失败重试固定原轮条件、输出偏好和 asOf，不读取当前界面选择。
- [x] 新轮按当前生效规则；重试沿用原任务条件/asOf 并复核规则版本：若原版本已不适用，返回明确“规则已更新，请重新提问”，不静默混版执行。重复重试沿用已有结果和幂等约束。
- [x] 成功校验的只生成任务可推进已确认业务条件；失败不推进。解释和聊天不覆盖业务筛选。用当前 snapshot/confirmed/draft JSON 增加版本化状态，优先不新增表列；若确需迁移须向前新增且写中文 COMMENT，不改旧迁移。
- [x] 已确认 V008 的 agent_turns.release_version 为 NOT NULL：新增下一可用 Flyway 编号的 `Vxxx__chat_turn_release_optional.sql`，将该列改为可空并保留非空外键、添加中文 COMMENT。普通聊天写 null，不读生效版或造伪版本；业务SQL任务继续要求非空规则，聊天不写SQL审计。在隔离MySQL补旧库升级、新聊天保存及混合历史读取回归并运行通过；同步需求文档历史/失败语义。
- [x] 同事务保存完整内部快照和审计；只生成标记未执行且 executedAt=null，不能因 sqlResult=null 被判失败。服务端响应投影统一应用 outputPreference，含列表/详情/重试；RESULT_ONLY 的 SQL、参数和包含 SQL 的说明不返回。
- [x] 原始 SQL、数据库错误、提示词和内部异常不拼入用户 message。旧快照无协议版本仍可读取，不重新运行模型/查询。
- [x] `./backend/mvnw.cmd -f backend/pom.xml '-Dtest=AgentConversationServiceTest,AgentWorkflowTest,AgentHistoryProjectionTest' test` 通过。

<!-- openspec-task: 6.1 -->
### Task 6: 前端统一入口及每轮输出选项

**Files:** `frontend/admin/AgentScreen.vue`、`frontend/shared/agent-client.ts`、`frontend/tests/unit/agent-client.test.ts`；新增 `frontend/tests/browser/chat-agent.spec.cjs`，更新旧 Agent/SQL 浏览器用例，新增隔离 API mock 配置 `frontend/playwright.chat-agent.config.cjs`（沿用现有 business 配置的 webServer/浏览器方式）。

**Interfaces:** `askAgent(id, question, options?: { returnSql: boolean; returnQueryResult: boolean })`；未选时 options 省略。类型覆盖 CHAT/SQL_GENERATED 和输出偏好、执行状态及可选 SQL 参数说明，保留旧轮次展示兼容。

- [x] 直接实现输入框下两个同 name 的单选框及“恢复默认”；删除 METRIC/SQL 会话模式选择，普通聊天始终能发送，索引未就绪不再禁用整个输入框。
- [x] 未选不发送两个字段；仅 SQL 发送 true/false，仅结果 false/true。发送时固定选项快照，等待过程中切换不影响在途请求；新普通提问按当前选择，重试不带新选择。
- [x] SQL_ONLY 显示 SQL/绑定参数和“未执行”，不显示空结果为“0条”；RESULT_ONLY 只显示实际数据及范围、单位、版本；BOTH 同时展示，实际失败不能伪装为零值。CHAT/EXPLAIN 不显示无关 SQL 卡片。
- [x] 扩展客户端测试和拦截式浏览器验收：初始默认、两选项、恢复默认、文字优先级响应、历史及重试展示、请求失败、旧历史兼容；不仅断言 DOM 隐藏，还检查 API mock 的响应/请求契约。
- [x] `pnpm --dir frontend test --runTestsByPath tests/unit/agent-client.test.ts`、`pnpm --dir frontend exec playwright test --config playwright.chat-agent.config.cjs` 通过；拦截式测试不宣称证明后端零执行。
- [x] 同步 README 的输出选项用法及 docs/mvp-test-plan.md 的对应验收用例。

<!-- openspec-task: 7.1 -->
### Task 7: 真实依赖验收、架构自查及文档交付

**Files:** 新增 `backend/src/test/java/com/commerce/dataagent/service/agent/ChatSqlAgentIntegrationTest.java`；更新架构测试、已有 `service/business/SqlAgentGraphTest.java` 的过时模式断言、README 与 `docs/` 下实际需求/技术栈/MVP测试文档（执行前用 `rg --files docs` 定位现存文件，不创建重复文档）；新增验收记录 `docs/superpowers/reports/2026-12-12-chat-sql-agent-acceptance.md`。

- [x] 集成测试沿用 `COMMERCE_BUSINESS_IT=true` 与独立端口13319测试库；业务数据准备和断言走测试 Mapper，不新增 JdbcTemplate。真实只读查询、快照持久化与审计一起验证；SQL_ONLY spy execute=0，RESULT_ONLY execute=1 且 VO 无 SQL，默认 BOTH 与看板同条件数值一致。禁止迁移或清空日常演示库。
- [x] 覆盖委派后权限失效、规则切换、检索失败、模型格式错误、空数据、超时、重复重试与旧历史。只读连接和 AST 失败必须封闭，不放宽证明规则换取模型通过率。
- [x] 真实 Milvus + 模型另行验收以下最小集：问候、SQL概念解释、口径解释、本周实付、家居按天追问、仅SQL、仅结果、模糊销售额、缺数据转化率；记录每项实际路径、版本、输出偏好和是否执行。缺少凭据或依赖时写“未验证”及原因，不以 stub 冒充。
- [x] 当前主智能体自查：SqlAgent 只有生成权限，Graph 的条件边真实存在，业务原文 regex 决策已移除，历史投影无泄漏，旧会话可读，MyBatis/分包边界符合 AGENTS；按影响修正 `architecture/PackageBoundariesTest.java`。
- [x] 跨模块收尾仅做一次完整检查：确认 `java -version` 为21，运行 `./backend/mvnw.cmd -f backend/pom.xml test`、`pnpm --dir frontend test`、`pnpm --dir frontend build`；另外运行本计划涉及的隔离集成/浏览器检查。通过后无相关变化不重跑，只读失败摘要。
- [x] 核对各任务已同步的需求、技术栈、README和MVP测试文档与真实实现一致。验收记录区分 mock、真实 MySQL、真实 Milvus、真实模型及跳过项；执行 `openspec validate unify-chat-sql-agents --strict` 通过后，仅按实际验收结果勾选本计划及对应变更 tasks.md，不改其他活动变更或已归档MVP记录。

## 完成判据

1. 单一 ChatAgent 入口能够在同一会话完成聊天、解释、查数和生成 SQL，所有数据查询统一调用 SqlAgent。
2. 两个 Agent 具备独立角色与类型化协议，结构错误不能进入执行阶段；Agent 间不再靠问句 regex 判定业务。
3. 输出优先级和请求字段契约一致；SQL_ONLY 零执行，RESULT_ONLY 响应无 SQL，默认 BOTH 返回校验后 SQL 及真实结果。
4. Milvus/规则/目录固定版本，执行仍受 AST、口径、只读权限及预算限制；历史、重试和候选试问隔离不退化。
5. 核心用例、相关回归、一次跨模块全量检查及主智能体自查完成；真实依赖未验证项如实列出，不能宣称全部验收通过。
