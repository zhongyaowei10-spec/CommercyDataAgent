# 有限 SQL 修复与补查验收记录

2026-12-13，变更 `bound-sql-repair-and-retrieval` 第 5 组，main 工作区。依据 [原设计第 6 节](../specs/2026-12-13-sql-repair-and-retrieval-tools-design.md) 和 [九条问法基线](2026-12-12-chat-sql-agent-acceptance.md)。

## 真实经营问法

使用本轮构建的应用，demo 配置，deepseek-flash、Ollama qwen3-embedding:0.6b（1024 维）、MySQL 13329、Milvus 19559、应用 18129。准备 V1 知识和 S1 结构索引后，在原隔离库复用已支付订单，新建会话 198，按 scripts/chat-sql-live-acceptance.ps1 的问法和输出偏好顺序发起请求。此次用本地临时脚本跳过重复下单，增加快照摘要查询和共享指标校验。未复用旧答案。

下表次数依次为 SQL 模型、工具、修复、经营 SQL。耗时取服务端 durationMs，包含意图识别等步骤。金额为元。每轮工具增量均为 0，无工具记录，修复原因均不适用。真实模型未触发补查或修复，不能由本次结果估计其自然触发率或收益。

| 轮次 | 问法 | 结果 | 次数 | Agent / 共享指标 | 耗时 ms |
|---|---|---|---|---|---:|
| 404 | 你好 | CHAT | 0 / 0 / 0 / 0 | — | 13953 |
| 405 | SQL 是什么？ | CHAT | 0 / 0 / 0 / 0 | — | 3174 |
| 406 | 退款金额按哪一天算？ | EXPLAIN | 0 / 0 / 0 / 0 | — | 1061 |
| 407 | 本周实付金额是多少？ | QUERY | 1 / 0 / 0 / 1 | 318 / 318 | 2725 |
| 408 | 只看家居，按天展开 | QUERY | 1 / 0 / 0 / 1 | 258 / 258 | 2423 |
| 409 | 本周实付金额是多少？ | SQL_GENERATED | 1 / 0 / 0 / 0 | — | 2134 |
| 410 | 帮我生成本周实付金额的 SQL | QUERY | 1 / 0 / 0 / 1 | 258 / 258 | 2837 |
| 411 | 销售额是多少？ | CLARIFY | 0 / 0 / 0 / 0 | — | 682 |
| 412 | 昨天转化率是多少？ | MISSING_DATA | 0 / 0 / 0 / 0 | — | 674 |

9 项全部符合基线。409 指定仅 SQL，返回已校验的 SQL 和 NOT_EXECUTED。410 指定仅结果，覆盖文字中的生成 SQL 请求，响应未返回 SQL、绑定参数或计算说明。首轮问候耗时最高，单次样本无法判断原因。

- 以 run_id 核对 agent_turns 和 agent_sql_runs。9 个独立轮次各经过一次 saveTurn。5 条审计中 407、408、410 有 executed_at，409 和 412 均未执行。模型和工具计数取 snapshot_json 中 sqlLoopState 与 sqlToolState.toolCallRecords。
- 每次 QUERY 按响应中的 rangeStart、rangeEnd、categoryId 和规则版本调用 GET /api/admin/analytics/dashboard，对照 metrics.paidAmount 和问数金额列合计。V1 的本周区间从北京时间 12 月 7 日零点开始，左闭右开。407 的截止时刻为 12 月 13 日 19:18:37.134，408 继承该区间，410 继承 409 的区间至 19:18:43.125，家居分类 ID 为 1。
- 本次复核只保存汇总证据。重跑时应在隔离库检查订单时间是否仍落在本周，避免重复下单或沿用过期金额。

## 13 组场景核对

测试类均位于 backend/src/test/java/com/commerce/dataagent。下表分别标明真实问法、集成测试和规则测试的证据。确定性最长路径使用可编排的 SQL 模型替身和固定业务增量，结构工具读取真实授权目录。真实 Milvus 业务检索另由 retrievalToolReadsPublishedKnowledgeWithoutExecutingBusinessSql 覆盖。

| 组 | 场景 | 证据和结果 |
|---|---|---|
| 1 | 聊天、口径、委派前澄清 | 404–406、411 及 AgentGraphTest，SQL 模型、工具、经营查询均为 0。 |
| 2 | 首份正确 | 407 及 ChatSqlAgentIntegrationTest，首次生成即通过，执行一次，默认有 SQL，金额与同版看板一致。 |
| 3 | 单工具补查 | ExecuteRetrievalToolServiceTest.singleSupplementResumesOnceAndExecutes 分别使用业务和结构工具，初召回一次，新增同版证据，模型两次、执行一次。另测有界目录。 |
| 4 | 双工具再修复 | ChatSqlAgentIntegrationTest.longestPathSavesOnceAndExecutesOnlyValidatedStatements 验证 INITIAL → AFTER_TOOL → REPAIR，业务增量 extra-paid，时间字段错误 METRIC_TIME_FIELD，3 / 2 / 1 / 1，最终 258 元。 |
| 5 | 最长路径仅 SQL | 同一参数化测试，3 / 2 / 1 / 0，SQL_GENERATED，无查询结果。 |
| 6 | 整批拒绝 | ExecuteRetrievalToolServiceTest 验证第二项越权时第一项也不执行。SqlToolPolicyTest 覆盖未知工具、重复项，RemoteSqlIntentModelTest 在解析时拒绝混发候选。 |
| 7 | 无增量、依赖失败、重复申请 | ExecuteRetrievalToolServiceTest 覆盖空增量不回流、第二项失败丢弃首项、再次申请停止。 |
| 8 | 修复失败或未变化 | AgentGraphTest 覆盖 REPAIR_EXHAUSTED、UNCHANGED_CANDIDATE、只改绑定类型后通过，以及仅改绑定值指纹不同且反馈脱敏。ExecuteRetrievalToolServiceTest 验证有无前置补查均不能在修复时再次申请工具。 |
| 9 | 安全和协议拒绝 | SqlPolicyTest、SqlValidationServiceTest、RemoteSqlIntentModelTest 覆盖多语句、未授权字段、缺筛选条件、参数格式。SqlAgentGraphTest 检查拒绝后零执行，AgentHistoryProjectionTest 检查失败候选未保存。 |
| 10 | 同期整对校验 | comparisonRepairValidatesBothBeforeExecution 首次同期聚合错误，模型两次，成功执行两次、失败零次。最长路径同期使用 3 / 2 / 1 / 2，反馈指向 COMPARISON，审计序号 1、2。 |
| 11 | 缺数据、澄清、空集合 | 412 预检缺事实、411 澄清。emptyDailyRowsAreSuccessfulWithoutRepair 分组返回零行，模型和查询各一次，无工具和修复。 |
| 12 | 预算和超时 | ExecuteRetrievalToolServiceTest 验证预算不足不启动模型或工具，批中超时丢弃增量。SqlExecutionServiceTest 检查同期超时不重跑本期，失败输出由历史投影测试核对。 |
| 13 | 输出、历史、版本、重试、追问 | 408、410 及 AgentHistoryProjectionTest、ChatAgentWorkflowTest、ChatSqlAgentIntegrationTest、SqlAgentGraphTest 验证兼容读取、计数隔离、重试幂等、版本固定及失败不改写草稿。 |

## 验证记录

在仓库根目录使用 JDK 21.0.13.1。隔离测试打开 COMMERCE_BUSINESS_IT=true，COMMERCE_BUSINESS_MYSQL_PORT=13329，COMMERCE_TEST_MILVUS_PORT=19559。

- `.\backend\mvnw.cmd -f backend/pom.xml "-Dtest=ChatSqlAgentIntegrationTest,SqlAgentGraphTest,ExecuteRetrievalToolServiceTest" test` 34 项通过，无跳过。
- 默认配置 `.\backend\mvnw.cmd -f backend/pom.xml test` 共 202 项，144 通过、58 跳过、0 失败或错误，含 PackageBoundariesTest 10 项全部通过。随后 -DskipTests package 成功。
- 自查后仅补充测试，用同一隔离配置运行 `-Dtest=ChatSqlAgentIntegrationTest#emptyDailyRows*,ExecuteRetrievalToolServiceTest#noModel*+repairRejects*,AgentGraphTest#changingOnly*`，5 项通过。各批统计有重叠，不累加。
- 主智能体自查了保存次数、审计、比较查询、输出偏好、证据范围及跳过项。git diff --check 检查相关测试通过，OpenSpec 严格校验通过。
