# 经营问数 Agent 的有限 SQL 修复与按需检索设计

2026-12-13 · 方案 A · 代码级设计，待评审

## 1. 要解决的问题

运营问「本周实付金额是多少」时，模型可能缺少支付事件的字段说明，也可能已拿到正确口径，却用了下单时间。这两种情况要分开处理。前者在生成候选之前补证据，后者在明确违反已发布口径时修正候选。缺少经营数据、用户没给足条件、权限不足和数据库不可用各走原有出口。

已选定由模型主动申请检索，Graph 审核并执行。ChatAgent 保持唯一入口，SqlAgent 是同一服务内的 SQL 专业角色。保留初始 RAG、只读校验、输出偏好与历史问答约束。首版只处理单个已解析的查询任务及其同期比较，不做经营分析规划、任务拆解、通用工具注册、子图或自主执行 SQL。

下文的协议字段、错误码、预算数值和类名是本次建议，尚未实现。Java 路径均相对 `backend/src/main/java/com/commerce/dataagent/`。

### 方案取舍

| 方案 | 如何决定补查 | 取舍 |
|---|---|---|
| **A，采用** | 模型在结构化响应中提出请求，Graph 按白名单、版本、权限、预算审核 | 可以知道模型缺的具体证据，代价是最多增加一次模型往返。模型不申请时不猜测补查 |
| B | 服务端识别缺口并选工具 | 容易测，但需要维护大量自然语言与字段映射规则 |
| C | 模型申请和服务端主动补查并存 | 能兜底遗漏，需要额外解决触发冲突、计费和证据顺序 |

借鉴本地 DataAgent 的 `SqlGenerateNode` 将失败候选和原因交回模型、`PlanExecutorNode` 由程序决定分派目标的做法。这里将反馈限制在执行前，避免把数据库异常或真实数据送回模型。Spring AI 客户端不挂自动执行的 `@Tool` 回调，工具调用始终经过 Graph。

## 2. 主图和职责

在 `config/AgentGraphConfiguration` 的同一个 `StateGraph` 增加两个节点。保留 `loadContext → recognizeIntent → resolveTask`，聊天直接组装答案，口径解释沿用 `retrieveKnowledge → composeAnswer`。下图只展开查询与生成 SQL 路线。

```text
delegateSqlAgent  ── NEED_TOOL ──→ executeRetrievalTool
   │                                  ├─ 有新增证据 → delegateSqlAgent (AFTER_TOOL)
   │                                  └─ 拒绝、空增量或失败 → composeAnswer
   ├─ CLARIFY / MISSING_DATA / FAILURE → composeAnswer
   └─ READY → validateSql
                 ├─ 可修复且有预算 → prepareSqlRepair → delegateSqlAgent (REPAIR)
                 ├─ 拒绝、修复耗尽或失败 → composeAnswer
                 ├─ 通过且仅 SQL → composeAnswer
                 └─ 通过且要结果 → executeQuery → composeAnswer

composeAnswer → saveTurn → END（每轮各一次）
```

| 位置 | 拟做调整 |
|---|---|
| `service/agent/DelegateSqlAgentService.apply` | 首次从当前轮创建任务和授权快照。再次进入只读取已冻结的任务，构造新的有界模型输入。每次进入至多调用一次 SQL 模型 |
| `service/sql/SqlAgentService` | 从 `generate` 拆出 `prepareContext(task)` 与 `generateOnce(input)`。前者做任务、过滤字段、物理目录、规则、事实覆盖、初始业务与结构召回检查，后者只做单次模型调用和协议校验。预检提前结束时模型调用计数为零 |
| `service/agent/ExecuteRetrievalToolService`（新增） | 校验整批请求，顺序分派到两个固定方法，合并并裁剪结果。通过才允许回到委派节点 |
| `service/agent/ValidateSqlService` | 原有非 READY 路由映射移到委派出口。只接收 READY，调用 `SqlValidationService.validateAll`，按结构化结果选择修复、终止或放行 |
| `service/agent/PrepareSqlRepairService`（新增） | 保存一次性的候选和反馈，清理旧结果，消耗修复资格，切换阶段。禁止在这里调用模型或数据库 |
| `domain/rule/sql/SqlLoopPolicy`（新增） | 纯 Java 判断阶段、次数、反馈类别和剩余预算。由节点写入下一步，条件边只读取决定，不在边上修改状态 |
| `ExecuteQueryService`、`SqlExecutionService` | 仅接收完整校验通过的 SQL，执行后无回边。保留原有执行失败、空结果和比较失败语义 |

内部下一步建议用 `SqlNextStep = TOOL / VALIDATE / REPAIR / EXECUTE / ANSWER`，不扩展面向用户的 `RouteDecision`。各节点进入时先默认 `ANSWER`，仅在对应成功条件成立后设置其他值。不能仅凭入口留下的 `QUERY` 执行 SQL。Graph 条件边使用显式映射，异常或未知值关闭执行路径并留下失败码。

## 3. 模型协议与两个检索 Tool

### 3.1 内部协议 v2

修改 `domain/dto/sql/SqlModelInput`、`SqlAgentResult`、`SqlGenerationStatus`、`domain/rule/sql/SqlProtocolRules`、`integration/chat/StructuredModelClient`、`RemoteSqlIntentModel` 与测试模型。只升级 SQL 模型输入和响应。`SqlAgentTask`、ChatIntent、前端请求与历史快照各自维持现有契约。线上模型响应严格校验 v2，读取旧快照时兼容 v1 和缺省集合。

在现有 task、catalog、rules、knowledge、coverage、remainingMillis 上增加 `phase`、`allowedTools`、`toolResults`、`repairContext`。`INITIAL` 允许两种工具，`AFTER_TOOL` 和 `REPAIR` 的允许列表为空。修复阶段只多带上一份候选及一条脱敏反馈，已合并的证据仍然可见。客户端同时更新 BeanOutputConverter 的结构约束、严格字段检查和提示词，保留参数 `{type,value}` 的类型协议。禁止从自由文本或 Markdown 里提取工具或 SQL。

示例为模型一次提出两个请求。`requestId` 只在本轮关联结果，服务端独立生成去重键。

```json
{
  "protocolVersion": 2,
  "status": "NEED_TOOL",
  "candidate": null,
  "missingFields": [],
  "evidence": [],
  "failureCode": null,
  "toolRequests": [
    {
      "requestId": "biz1",
      "name": "searchBusinessKnowledge",
      "arguments": {
        "query": "实付金额按哪个事件时间统计",
        "types": ["METRIC_DEFINITION", "FIELD_DEFINITION"],
        "topK": 3
      }
    },
    {
      "requestId": "schema1",
      "name": "describeAuthorizedSchema",
      "arguments": {
        "tables": ["q_order_events"],
        "columns": []
      }
    }
  ]
}
```

- `NEED_TOOL` 只允许 1 至 2 项、每种至多一次，禁止同时给候选、缺项或失败码。其余状态的 `toolRequests` 必须为空。`READY` 必须有完整候选，比较最多一层。
- `CLARIFY` 要给可让用户补充的字段，`MISSING_DATA` 要能从服务端覆盖信息核实，`FAILURE` 只允许受控失败码。无法证明的缺数、伪造证据、无效状态组合、未知字段或错误参数类型均为协议失败。响应的 `evidence` 要求为空，最终引用一律由服务端填充，区分模型响应检查和服务端加工后的结果校验。
- 使用按名称区分的 `BusinessKnowledgeArgs` 和 `AuthorizedSchemaArgs`。若模型供应商不支持联合 JSON Schema，先读取封闭的请求信封，再按枚举反序列化并拒绝未知字段。业务服务不接收未检查的 Map、任意类名或方法名。

### 3.2 工具边界

| 工具 | 参数和审核 | 具体数据路径 | 结果 |
|---|---|---|---|
| `searchBusinessKnowledge` | `query` 去首尾空白后 1–200 字，`types` 为非空白名单子集，`topK` 默认 3，允许 1–5 | 从 `SqlKnowledgeService.recall` 提取同版检索方法。沿用精确别名与 Milvus 候选 ID，经 `KnowledgeMapper.releaseEntries` 同版回表，按类型过滤和去重后截取前 K。补查不能覆盖已解析指标 | 只给 `entryId, type, targetId, title, body, version, source`。类型限 `METRIC_DEFINITION / BUSINESS_ALIAS / QUESTION_EXAMPLE / FIELD_DEFINITION` |
| `describeAuthorizedSchema` | `tables` 为 1–3 个明确的授权查询对象名，`columns` 为空表示请求这些对象的可见列，否则必须是它们的限定列名。禁止通配符 | 从 `SqlCatalogService` 提供的本轮授权快照投影，复用 `SqlIndexService` 的结构说明与已有关系。只返回两端均可见的允许关联。粒度、覆盖信息仅在有已登记来源时提供 | 只给 `schemaVersion, tables, columns, types, relations` 及已知粒度与覆盖说明。无样例行、业务值、物理库探测或自由 SQL |

`describeAuthorizedSchema` 适合模型已从任务或知识中知道对象名、需要确认字段或关联的场景。首版不支持用第一项结果动态拼第二项参数。只知道业务词时可单独申请知识工具。初始 `SqlIndexService.recall` 仍负责发现候选对象。若初始预检已因缺少业务对象或范围过大退出，不通过 Tool 绕过该限制。

执行顺序如下。

1. 在 `domain/rule/sql/SqlToolPolicy` 先验证阶段、工具数、唯一请求 ID、参数、归属和版本。版本、身份、范围、时区和截止时间由服务端注入。模型提交这些覆盖字段时拒绝整批。对规范化查询、排序后的类型或表列集合和本轮版本计算请求键，重复请求整批拒绝。未知对象和越权对象返回相同的受控提示。
2. `ExecuteRetrievalToolService` 对通过审核的一批请求依次执行。每项执行前复核预算和授权，变更即停。检索结果为不可信资料，不能修改系统指令、任务、规则或权限。禁止把工具名直接映射为 Spring Bean 调用。
3. 暂存 `SqlToolResult(requestId, name, status, evidenceIds, schemaRefs, addedCount)`，正文和结构只存一份。业务证据按版本与 entryId 去重，结构按目录版本、对象、列及关系去重。与**首轮实际给模型的内容**比较，不能把完整授权目录误作已提供证据。
4. 沿用最多 12 张表、150 列，建议合并后的文档总数上限 24。保留任务、口径、必要关联、已确认过滤列和必需证据，先裁掉低相关的非必需材料。不能容纳完整必要信息时走 `CLARIFY(scope)`，不截断关系或静默丢弃强制条件。工具摘要引用合并后的内容，避免重复注入正文。
5. 一项为空、另一项有增量时可继续。整批成功且裁剪后仍有新增信息才进入 `AFTER_TOOL`。整批零增量返回 `TOOL_NO_NEW_EVIDENCE`，不再调用模型。可明确指出缺什么业务条件时才澄清，否则进入现有失败路线。任一依赖失败或中途过期时丢弃这批增量，无部分回流。初始 RAG 的同版唯一精确映射降级规则保持原样，补查失败不会触发另一条猜测路径。

## 4. 有限 SQL 修复

### 4.1 在失败源头分类

当前 `ValidateSqlService` 将 `IllegalArgumentException` 统一归为 `SQL_REJECTED` 并要求用户澄清。`PublishedMetricPolicy.reject()` 等通用拒绝点无法分辨口径错误和无法证明的复杂表达式。拟在能判定具体原因的位置抛出携带类型的 `SqlValidationException`，其余未知拒绝默认不可修复。`SqlPolicy`、`SqlParameters`、`SqlFilterPolicy`、`PublishedMetricPolicy` 只报告事实，由 `SqlLoopPolicy` 的白名单决定能否修复。不得解析异常文案、匹配 SQL 关键词或采用模型自报的错误类别。

| 服务端观察结果 | 进入修复 | 处理方式 |
|---|---|---|
| 已确认单条只读候选，局部语法或已授权表的别名引用有误 | 可 | `SQL_SYNTAX`、`ALIAS_REFERENCE`。解析失败且无法证明语句边界或对象权限时拒绝 |
| 参数协议正确，占位符数量或可证明的绑定类型不匹配 | 可 | `BIND_COUNT`、`BIND_TYPE`。仅允许沿用原任务值，禁止借修复放宽过滤 |
| 已发布规则明确要求另一聚合或时间字段，任务指标、日期范围等均不变 | 可 | `METRIC_AGGREGATION`、`METRIC_TIME_FIELD`。必须能从同版本规则给出唯一期望值 |
| 未授权或未知对象、写入、多语句、危险函数、遗漏强制过滤、变更原统计范围、证据不足以证明安全 | 否 | 直接拒绝，不回传失败 SQL，不执行。安全和范围拒绝优先于局部可修复错误 |
| 非法 JSON、参数结构非法、缺失候选、状态矛盾、模型重复申请工具 | 否 | 协议失败，禁止通过额外模型调用让模型修自己的协议 |
| 用户条件不足、事实缺失、依赖失败、时间用尽、数据库已开始执行 | 否 | 分别走澄清、缺数据或相应失败出口。成功空结果照常返回 |

为避免先遇到局部错误就跳过更严重的问题，先做安全、作用域和任务不变量检查，再判断可修复错误。无法完成前置检查时不开放修复。首版仅开放能够由现有解析器和规则明确证明的分支。

### 4.2 校验与回边

`SqlValidationService.validateAll(task, result)` 对本期和可选同期各校验一次，返回 `ValidatedSqlPair(current, comparison)`，两条全部通过后才写入 run。现有 `validate` 内部已经调用 `validateComparison`，调整后主图避免再重复校验。同期有错也要在首次执行前发现。采用整对重新提交并重新校验的方式，避免混用两次候选。

建议的 `SqlValidationFeedback` 示例，字段值由服务端从已授权、已发布的规则生成。

```json
{
  "target": "CURRENT",
  "category": "METRIC",
  "errorCode": "METRIC_TIME_FIELD",
  "repairable": true,
  "violationField": "timeField",
  "expected": "支付事件时间",
  "actual": "下单时间",
  "repairInstruction": "沿用原时间区间和过滤条件，按本轮已发布的支付事件时间统计。"
}
```

`target` 区分 `CURRENT / COMPARISON`。仅允许白名单内的期望值、实际值和修复指引。无堆栈、原始数据库错误、敏感实参或其他对象名。修复上下文中的上一份候选限已通过安全前检的本轮内容，绑定值沿用任务可见范围，敏感值用参数位置和类型代替。

```text
收到 READY → 计入候选次数 → 校验任务不变量和安全边界
  违反边界 → 终止
  修复候选与上一份指纹相同 → UNCHANGED_CANDIDATE → 终止
  完整校验通过 → 仅 SQL 或按偏好执行
  白名单错误且尚未修复、预算充足 → prepareSqlRepair
  其余 → 终止并保留失败分类
```

指纹包含主查和同期的规范化 SQL、按顺序的参数类型与值、指标声明。使用解析器或保留字面量的词法规范化，仅忽略无意义排版，避免把修正参数后的 SQL 当作重复。指纹只用于本轮去重，不作为放行依据。修复后再次失败记 `REPAIR_EXHAUSTED` 并保留原错误码。业务条件仍明确时不向用户虚构缺项。

## 5. 运行状态和预算

### 5.1 状态归属

在 `domain/dto/agent/AgentRunState` 增加三个 SQL 专用字段。运行状态只属于当前 runId，服务对象不保存对话级可变值。

| 对象 | 主要字段 | 生命周期 |
|---|---|---|
| `SqlLoopState` | `phase, nextStep, modelCallCount, generationCount, repairCount, toolRoundCount, toolCallCount, previousCandidateHash, terminationReason` | 首次进入初始化，各节点更新。终态仅保留计数和原因摘要 |
| `SqlToolState` | `pendingToolCalls, requestedKeys, toolResults, additionalEvidence, additionalCatalog, toolCallRecords`，另持有首轮有界上下文 | 工具请求消费后清空。保留最终合并上下文供后续生成与校验使用，结束时移除内部工作数据 |
| `SqlValidationFeedback` | `target, category, errorCode, repairable, violationField, expected, actual, repairInstruction` | 只传给一次修复调用，终态只存错误码和目标 |

首次创建的 `sqlTask` 和 `sqlCatalog` 保留完整授权快照，仅服务端校验使用。复制已解析条件、过滤、比较范围、必需事实、历史摘要、版本、`sqlAsOf` 和输出偏好，后续模型调用只接收 `modelTask` 裁剪副本。规则读取明确带 `releaseVersion`。回边不重复识别意图、构建快照或跑初始 RAG。若检测到授权失效、版本不再可用或物理结构不符则终止，不静默换版。

进入修复前，将安全前检通过的失败候选移入 `SqlLoopState.previousCandidate` 临时字段，记录指纹并增加 `repairCount`。两种回边都清除上轮 `sqlAgentResult, sqlCandidate, validatedSql, comparisonSql, sqlResult, comparisonResult` 和过期的消息、路由决定、执行状态。仅允许从非终态回流，不能清除已发生的权限、依赖或超时失败。修复调用结束即释放旧候选。最终失败清掉所有未经校验的候选引用。

### 5.2 有限次数和真实时间

以下次数是每轮上限，建议集中在 `SqlLoopPolicy`。次数与时间任一不满足就停。

| 计数 | 上限 | 计数时点 |
|---|---:|---|
| `modelCallCount` | 3 | 实际调用 SqlAgent 模型前加一，包含抛错调用，不含 ChatAgent 意图识别 |
| `generationCount` | 2 | 每份符合结构协议的 READY 加一，主查与同期算一份。NEED_TOOL 不产生候选 |
| `toolRoundCount` | 1 | 首次请求批次通过审核、准备执行时加一 |
| `toolCallCount` | 2 | 每项实际分派前加一，每种至多一次。初始 RAG 不计入 |
| `repairCount` | 1 | 准备修复前消耗，全轮共享，修复阶段禁止工具申请 |
| 经营 SQL 执行次数 | 0 / 1 / 2 | 仅 SQL 为 0，普通查最多 1，比较最多各 1。与工具内部知识读取分开统计 |

阶段只允许 `INITIAL → AFTER_TOOL → REPAIR` 或 `INITIAL → REPAIR`，任一阶段均可结束。最长成功路径为 3 次 SQL 模型调用、1 批 2 项工具、2 份候选、1 次修复。禁止数据库执行失败后回到生成，保留模型客户端 `maxRetries(0)`。

沿用 `AgentRunTiming.elapsedMillis(run, clock)`，自进入本轮起共享 45 秒，不能在 SQL 委派或回边重新计时。建议按以下方式控制新调用。

- `remaining = 45000 - elapsedMillis`。生成阶段建议为收尾预留 1000 ms，再按需要执行的经营 SQL 条数每条预留 5000 ms。仅生成 SQL 无执行预留。预留属于预算策略，实际数据库单条超时仍受原上限约束。
- 每次模型调用前按最新剩余值减预留，不足 1000 ms 即停止，实际请求超时取可用值与现有 30 秒上限的较小值。同步更新 `SqlModelInput` 和其中任务副本的 remainingMillis。
- 每项工具执行前减掉上述预留和回流模型至少 1000 ms，余额必须为正。把预算传给实际的向量检索、嵌入和 MyBatis 查询，调用返回再核对。若底层不能设置本次超时，必须有不超过余额的既有超时保障，否则不启动这项补查。禁止用额外异步任务伪装取消。
- 每条经营 SQL 执行前再核对剩余时间，保留收尾预算。超时停止后续动作，记录 `BUDGET_EXHAUSTED` 或对应执行错误，绝不重复已发起的查询。预留不能保证慢依赖或保存事务一定准点完成，验收要检查实际超时配置和调用次数。

### 5.3 持久化与对外表现

`AgentGraphConfiguration` 目前以 JSON 字符串和 `ReplaceStrategy` 在节点间传递 run，`AgentPersistenceService.save` 又将整个 run 写入快照。两者必须分开处理。

1. 图内序列化保留临时字段。不能给回边依赖的字段直接加 `@JsonIgnore`。用真实 JSON 往返测试确认字段可传递。
2. 保存时对 run 的副本做白名单投影，兼容现有历史、重试和明细读取所需字段。仅新增阶段计数、工具名称与状态、耗时、新增条数、错误码、修复目标、终止原因。保留既有合法证据、通过校验的最终 SQL 和参数审计。移除失败候选、旧指纹、原始工具参数、整批工作材料与修复提示，包括嵌套在 `sqlAgentResult` 中的副本。日志同样不得输出这些原文。
3. `SqlAuditService` 仍在保存事务内审计最终结果，`agent_sql_runs.attempt_no` 的 1、2 保持本期和同期含义。修复次数进快照摘要。首版预计无新增表、依赖或前端字段。
4. `AgentConversationService.turnView` 保持既有偏好优先级。仅 SQL 与明确要求生成 SQL 的对应路线只展示通过校验的 SQL，零执行。仅结果在即时、历史、重试响应中均不能出现 SQL、绑定参数或内部反馈。默认两者都返回。失败不展示草稿 SQL。
5. 真实条件缺失走 `CLARIFY`，事实缺失走 `MISSING_DATA`。协议失败、检索故障、修复失败等沿用 `RETRYABLE_FAILURE` 加受控失败码，不写澄清草稿，不推进确认条件。仅成功路线按原规则更新确认条件。
6. 用户显式重试创建新 run，保留条件、偏好和 asOf，重新鉴权、检查版本与幂等，循环状态归零。普通新问题使用当前生效规则，历史继续展示当时结果和版本。后续「那上周呢」只继承已确认业务条件，不继承工具、失败候选或预算。

### 5.4 失败映射和一轮示例

只有明确需要用户回答的缺项才设置 `pendingFields`。现有持久化逻辑对 `CLARIFY` 会写入草稿，不能把模型的校验错误映射到该状态。建议由服务端统一完成以下映射。

| 触发点 | 对外处理 | 后续行为 |
|---|---|---|
| 入口身份或会话归属不合法 | 按已有接口鉴权拒绝 | 不调用模型，不启动 SQL 循环 |
| 模型请求越过授权目录或给出不安全候选 | `RETRYABLE_FAILURE` 配 `TOOL_REJECTED` 或 `SQL_REJECTED`，只说明未通过校验 | 本轮立即结束。沿用现有显式重试入口，重试必须重新鉴权和生成，严禁回放被拒绝的请求 |
| 补查后仍没有新证据，且没有能让用户补充的明确字段 | `RETRYABLE_FAILURE` 配 `TOOL_NO_NEW_EVIDENCE` | 无递归补查，无澄清草稿 |
| 修复不变或耗尽 | `RETRYABLE_FAILURE` 配 `UNCHANGED_CANDIDATE` 或 `REPAIR_EXHAUSTED` | 内部单独记录最后的校验错误码，用户只看到本次未通过校验 |
| 回流后模型又要求调用工具 | `RETRYABLE_FAILURE` 配 `TOOL_ROUND_EXCEEDED` | 请求不进入工具分派，工具计数不变 |

以「本周实付金额是多少」为例，假设本轮已发布口径规定按支付事件时间统计，首轮证据不足，补查可以获得新增内容。

1. ChatAgent 固定指标、本周起点、截至时间和发布版本。SqlAgent 首次返回第 3 节的两项请求。此时模型调用 1 次，候选 0 份。
2. Graph 审核通过，依次补知识和结构。再次调用时模型返回本期候选，统计范围正确，使用了下单时间。若该列已经授权且可以独立证明其他约束成立，校验器给出 `METRIC_TIME_FIELD`。此时模型调用 2 次，候选 1 份，经营 SQL 执行 0 次。
3. 修复输入只增加这份候选和结构化反馈。第三次调用改用已发布的时间字段，重新校验后执行一次并保存。若只要求生成 SQL，校验通过后直接保存。若仍用原字段，终止且不执行。

## 6. 验收设计

用可编排的 `SqlIntentModel` 测试替身、受控时间和计数执行客户端验证确定性路径。下表的模型次数仅指 SQL 模型，查询次数仅指经营 SQL。每个落库场景还要断言每轮只有一次 `saveTurn`，图路径与终止原因一致。

| 场景 | SQL 模型 / Tool / 经营 SQL | 必须观察到的结果 |
|---|---|---|
| 普通聊天、解释口径、进入委派前要求澄清 | 0 / 0 / 0 | 无 SQL 循环，解释沿用原检索 |
| 本周实付金额，首份正确 | 1 / 0 / 1 | 与同版共享指标查询在相同 asOf、时区和区间下金额一致，默认带 SQL |
| 首次申请业务知识或结构，补查后通过 | 2 / 1 / 1 | 分别覆盖两种工具。初始召回只跑一次，二次输入新增同版证据，未暴露完整目录 |
| 两项补查后错用时间字段，修复成功 | 3 / 2 / 1 | 输入阶段依次为 INITIAL、AFTER_TOOL、REPAIR。反馈指向准确字段，执行的只有最终候选 |
| 同一案例只要求生成 SQL | 3 / 2 / 0 | 返回校验后的 SQL，状态 SQL_GENERATED，未执行 |
| 两项中一项越权、未知工具、重复项或混发候选 | 1 / 0 / 0 | 整批拒绝，连合法项也不访问，没有额外模型调用 |
| 零增量、依赖失败、补查后再次申请 | 1 或 2 / 最多 2 / 0 | 无增量或失败不回流，再次申请不分派，原因可区分 |
| 首份可修复，修复后仍错、原样或再次申请工具 | 2 / 0 / 0 | 分别停止于修复耗尽、候选未变或协议拒绝。只修改有效绑定值的合法修复另测通过 |
| 多语句、越权、缺强制条件、类型协议错误 | 1 / 0 / 0 | 不把候选发回模型，无执行，无失败候选落库 |
| 同期错误，整对修复成功 | 2 / 0 / 2 | 首次校验后两条都未执行，修复后各一次，审计序号仍为 1 和 2。修复失败则两条都不执行 |
| 无事实覆盖、真实缺条件、查到空集合 | 预检失败 0 / 0 / 0，空结果 1 / 0 / 1 | 分别缺数据、澄清、成功空结果，无错误修复 |
| 模型或工具前预算不足、执行时超时 | 按停止点计数 | 不启动超预算调用。同期执行超时不得重跑本期，不把部分数据当作完整结果 |
| 仅结果、历史 v1、规则切换、显式重试和追问 | 按相应路径计数 | 无对外 SQL 泄露，旧快照可读，单轮不混版，重试不继承计数，失败不污染确认条件 |

### 拟实施顺序和验证位置

1. 先用 `RemoteSqlIntentModelTest`、`SqlAgentServiceTest` 固定 v2 有效与非法响应、初始预检和模型可见范围。新增 `SqlToolPolicyTest` 覆盖整批审核、权限、去重、同版回表、零增量和上限。
2. 用 `SqlValidationServiceTest` 和新增 `SqlLoopPolicyTest` 驱动错误分类、组合错误优先级、比较原子性、指纹和预算边界。先锁住不可修复的反例，再逐项开放可证明的错误。
3. 用 `AgentGraphTest`、`ChatAgentWorkflowTest`、`ChatSqlAgentIntegrationTest` 接入两条回边，断言节点顺序、各类调用次数、图内 JSON 往返和终态。用 `AgentHistoryProjectionTest` 检查落库脱敏及三种输出偏好，运行 `PackageBoundariesTest` 确认分层。
4. 实现后在仓库根目录确认 JDK 21，先做相关测试，跨模块收尾执行一次 `.\backend\mvnw.cmd -f backend/pom.xml test`。再用 [既有真实问法基线](../reports/2026-12-12-chat-sql-agent-acceptance.md) 复核同版 MySQL、Milvus 和实际模型。逐例记录正确性、工具增量、修复前后错误码、耗时与调用次数。真实模型未触发补查时不强迫它调用工具，分支覆盖由确定性测试证明。

## 7. 评审边界

[主规格中的失败与重试要求](../../../openspec/specs/analytics-agent/spec.md) 明确不自动重试。后续若进入规格变更，应明确允许的范围仅为**同一轮、执行前、一次可证明的候选纠错**，保留依赖失败、查询执行失败和整轮均不自动重试的约束。此文档不改变现行规格。

建议优先评审三件事。一批工具能否满足首版、哪几类校验错误足以证明可修复、45 秒内的预留是否适合当前模型。DTO 具体采用普通类还是不可变载体、局部方法名及测试构造方式留给实现阶段，遵守根目录 AGENTS.md。
