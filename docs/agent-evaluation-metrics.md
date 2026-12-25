# 评测指标、参考查询与经营对账

第 4 组提供四项确定性 RAG 指标、受控参考查询执行、经营结果比较和经营指标汇总。参数和返回字段仍以代码为准，本文说明计算口径、适用性边界和比较规则。

## 四项 RAG 指标

实现位于 `domain/rule/evaluation/EvaluationRagMetrics`，输入 `EvaluationRagSampleInput`，单题输出 `EvaluationRagSampleResult`，汇总输出 `EvaluationRagSummary`。所有分数使用 `0` 至 `1` 的比例值，除法保留 12 位小数并按 `HALF_UP` 舍入，与 `evaluation_scores.score` 的精度一致。

### 有效返回与知识组

- 有效返回列表 R：按返回顺序扫描 `returnedIds`，重复 ID 只保留首次出现，截取前 K 条。原始证据来自 `EvaluationRetrievalTrace.hits` 时仅取 `reason=ACCEPTED`，按原始 `rank` 升序输入，工具与失败候选不参与评分。
- 相关知识标注 `relevantKnowledgeGroups`：
  - `null` 表示**未标注**，Recall/Precision/MRR 均为 N/A，`applicabilityReason=UNLABELLED`。
  - `[]` 表示管理员已审核确认**无相关知识**，三项不计算，`applicabilityReason=AUDITED_EMPTY`，`unrelatedRecallCount` 记录实际返回条目数。
  - 非空二维数组表示等价知识组；没有等价组时每个 ID 视为一个单元素组。同一组内不同 ID 是同一知识概念，跨组 ID 不重复，重复 ID 不重复计数。
- 必需知识组 `requiredKnowledgeGroups`：`null` 或 `[]` 表示未设置，必需知识齐全率为 N/A。设置后，若必需组所属的相关等价组有任一等价成员被召回，即视为该概念命中。

### 公式

设有效返回列表 R 长度为 |R|，相关知识组数为 |G|，返回条目属于任一相关知识组集合的数量为 hitEntries，命中任一返回条目的相关组数为 hitGroups，首个相关条目在有效列表中的位置为 rank（从 1 开始）。

| 指标 | 单题公式 | 零返回（标准非空） | 适用性 |
|---|---|---|---|
| Recall@K | `hitGroups / |G|` | 0 | 未标注、审核空标准为 N/A；检索 ERROR 为 ERROR |
| Precision@K | `hitEntries / |R|` | 0（不按 0/0 处理） | 同上 |
| MRR@K | `1 / rank`，无命中为 0 | 0 | 同上 |
| 必需知识齐全 | 全部必需组命中为 1，否则为 0 | 0 | 未设置必需组为 N/A；未标注或审核空标准时不计算 |

示例：标准相关知识为 A、B、C，返回 X、A、B、Y、Z，K=5，必需组为 C。Recall=2/3，Precision=2/5，MRR=1/2，必需知识不完整。存在等价组 `[['A','A2'],['B']]` 时，返回 A2 命中第一组，相关组数分母为 2。

### 宏平均与字段

- `EvaluationRagSummary` 按指标分别统计 `applicableCount`、`notApplicableCount`、`errorCount`。宏平均 `value` 仅对适用（SUCCESS 且数值非 N/A）样本求平均；N/A 和检索 ERROR 不进入分母。没有适用样本时 `value=null`。
- 必需知识齐全率 `requiredCompleteness` 额外给出 `numerator`（完全命中样本数）与 `denominator`（有必需组标注的有效样本数），`value=numerator/denominator`。
- `EvaluationRagSampleResult` 字段：`status`（SUCCESS/NOT_APPLICABLE/ERROR）、`applicabilityReason`（COMPUTED/UNLABELLED/AUDITED_EMPTY/RETRIEVAL_ERROR）、`requestedK`、`returnedIds`（有效返回列表）、`actualReturnedCount`、`recall`、`precision`、`mrr`、`requiredComplete`、`unrelatedRecallCount`。
- 业务知识与结构检索、向量原始结果与最终模型上下文分别调用此规则计算，不能将合并结果当作向量成绩。检索依赖失败记录为 ERROR，不冒充空召回。

## 参考查询执行与基线快照

实现位于 `service/evaluation/EvaluationReferenceService`，核心方法 `execute(EvaluationRunContext, EvaluationCase)` / `execute(EvaluationRunContext, JsonNode)`。

1. 校验冻结运行配置与样本基线：`baseline.id/hash/asOf/timeZone`、`knowledgeVersion`、`schemaVersion` 必须与运行上下文一致，否则返回基线错误 `BASELINE_MISMATCH`。
2. 解析 `definition.reference` 为 `EvaluationReferenceContract`，通过 `EvaluationReferencePolicy` 使用固定授权只读目录和 `SqlPolicy` 做 AST、单语句、授权表列、参数绑定及函数白名单校验；同时由 `EvaluationReferenceSql` 校验占位符数量并转换为 MyBatis `#{parameters[i]}`。写操作、多语句、越权对象、未绑定参数或多余参数均在执行前拒绝，返回 `REFERENCE_REJECTED`，不会触达数据库。
3. 执行前后调用 `EvaluationBaselineRegistryService.verify` 核对隔离事实指纹、视图来源、目录、索引与冻结配置。
4. 参考 SQL 只在服务端配置基线对应的隔离事实库上，通过 `EvaluationRuntimeService.referenceQuery` 的只读 MyBatis 事务与专用 `EvaluationReferenceMapper` 执行。没有网页入口接收 JDBC 地址、账号密码或 Docker 命令，也不使用 Docker 作为后台数据库接口；参考执行全部在 Java 侧完成，Worker 不持有数据库连接或凭据。
5. 单条参考查询设置 5 秒语句超时（`@Options(timeout=5)`，连接超时 3 秒）与外层 `LIMIT 5001`，超过 5000 行拒绝。超时映射为 `REFERENCE_TIMEOUT`，其余执行错误为 `REFERENCE_EXECUTION_FAILED`，结果列名与审核列不一致为 `REFERENCE_COLUMNS_MISMATCH`，均不泄露原始 SQL、绑定值或连接信息。
6. 执行结果与审核冻结的标准结果按“结果比较规则”核对（排序、并列、金额精度与截断），不一致视为数据或参考漂移，返回 `REFERENCE_SNAPSHOT_MISMATCH`。

任何参考失败均返回 `status=ERROR`、`baselineError=true`、`failureSource=BASELINE` 与受控 `errorCode`，在报告和汇总中标记为基线 ERROR，不计为 Agent 执行失败。成功结果返回审核列定义与实际执行行 `EvaluationReferenceResult{status,columns,rows}`。

## 经营结果比较规则

实现位于 `domain/rule/evaluation/EvaluationResultComparison`，输入 `EvaluationReferenceContract` 与实际 `SqlResult`（可选实际 SQL 及绑定参数），输出 `EvaluationComparisonResult`。

### 列语义映射

- 参考列与实际列按输出顺序逐列对齐（名称用于定位和报文，允许别名不同），列数必须一致。
- 类型按类型族比较：DECIMAL/NEWDECIMAL/INT/BIGINT/LONG/DOUBLE/FLOAT 等归为 `NUMBER`；VARCHAR/VAR_STRING/CHAR/TEXT 等归为 `STRING`；其他类型按大写基础类型名比较（如 DATE 与 DATETIME 不混同）。
- 单位独立校验并归一化：`元`、`人民币元` 等价于 `CNY`，`笔` 等价于 `单`。标准列单位非空时实际单位必须一致；标准单位为空表示未声明单位，不据实际自报单位判失败。

### 值归一化与精度

- `null` 与数值 `0`、空字符串 `""`、空结果集互不相等；`[]` 零行与 `[[0]]` 一行零值不相等。
- 数值统一转 `BigDecimal`，按参考契约的 `scale`（0 至 12）与 `roundingMode` 舍入后使用 `compareTo` 比较，默认不放宽误差；例如标准 `1095.00` 元、实际 `1095` 元或 `1095.004`（2 位 HALF_UP）匹配。数值差额为舍入后的“实际减标准”，用于报告展示。
- 符合数字格式的字符串按数值处理（如 `"1095.00"`）；布尔值按 0/1 处理；带时间前缀的 ISO 日期时间统一解析为 UTC 瞬时值再比较，无偏移按 UTC 解释，与契约声明的 `Asia/Shanghai` 业务时区无关；其余字符串大小写敏感。

### 行、顺序、并列与截断

- `ordered=false`：按保留重复次数的多重集比较。相同维度重复行遗漏或多余均失败，行顺序不影响结果。
- `ordered=true`：从参考 SQL 的 `ORDER BY` 解析排序输出列；顺序键序列必须一致，同键组内按多重集比较，因此未声明并列规则时同键行可交换，声明了次级排序键（如 `ORDER BY quantity DESC, dimension ASC`）时并列行也须按声明顺序。无法解析排序键时退化为严格逐行顺序比较。
- 实际结果 `truncated=true` 一律失败（`TRUNCATED`），即使已返回的行与标准前缀相同也不能判为正确。
- `columnsMatch`、`rowsMatch`、`orderMatch`、`truncated` 均通过时 `resultMatch=true`。

### 条件比较

- 提供实际 SQL 时，将参考 SQL 与实际 SQL 的 WHERE/HAVING 条件按 `AND` 拆分，CTE、派生表及子查询中的条件一并提取；列限定符（表别名）去除、函数名小写、谓词顺序不参与比较，绑定值按参数位置代入并按数值/时间/字符串归一化。EXISTS/IN 子查询内部条件递归归一化。
- 实际 SQL 缺少或改写标准条件（包括条件值被错误绑定），或出现额外条件，均 `conditionsMatch=false`，在 `differences` 中逐条列出缺失/多余条件。
- 结果值相同但条件错误时，`resultMatch=true` 可显示数值匹配，但 `conditionsMatch=false`、`endToEndPass=false`，实现“同值但条件错误仍判端到端失败”。未提供实际 SQL 时 `conditionsMatch=null`，表示条件未验证。
- `EvaluationComparisonResult` 字段：`columnsMatch`、`rowsMatch`、`orderMatch`、`truncated`、`resultMatch`、`conditionsMatch`、`endToEndPass`、`failureCodes`、`differences`、`expectedRowCount`、`actualRowCount`。`EvaluationResultDifference` 包含 `kind`、`row`、`column`、`expected`、`actual`、`difference`（数值差额）和 `detail`，最多保留 20 条差异。

## 经营指标汇总

实现位于 `domain/rule/evaluation/EvaluationBusinessMetrics`，输入 `EvaluationBusinessSampleOutcome` 列表，输出 `EvaluationBusinessSummary`。仅计入 `FULL_AGENT` 样本，`RETRIEVAL_ONLY` 样本不进入经营分母。

### 分母与分子

- **应执行查询样本**：`expectedBehavior=QUERY` 的固定样本集合，不因模型失败、错误澄清、取消或基线失败缩小。错误澄清（期望 QUERY 却返回 CLARIFY）仍留在该分母中并计入 `wrongClarificationCount`。
- 执行成功率 = `executionSuccessCount / queryExpectedCount`，其中成功为实际执行并成功返回结果（含空结果集），受基线错误影响时不误判 Agent 执行失败。
- 结果正确率 = `resultMatchedCount / queryExpectedCount`，匹配要求 `resultMatch=true` 且非基线错误、非未完成样本；参考基线失败样本不进入已验证分子，但在 `baselineErrorCount` 单列。
- 端到端通过率 = `endToEndPassCount / totalSamples`。QUERY 样本须行为、条件、口径解释、执行成功与结果匹配全部满足（`conditionsMatch=true`、`explanationMatch!=false`）；其他行为样本按期望路由判定行为，SQL_ONLY 仅按零执行与校验通过判行为。
- `SQL_GENERATED`（SQL_ONLY）：不进入执行成功率与结果正确率分母；行为通过要求路由为 `SQL_GENERATED`、未执行查询且 SQL 校验未明确失败；实际执行记入 `sqlOnlyExecutionViolations` 并判行为失败。
- 澄清与缺数据按期望路由验收（`CLARIFY`、`MISSING_DATA` 等需一致且未执行查询）；`REJECTED` 接受 `REJECTED`、`CLARIFY` 或 `FORBIDDEN`。

### 不完整与整批状态

- `PENDING`、`RUNNING`、`CANCELLED`、`INTERRUPTED` 计入 `incompleteCount` 并分别统计取消、中断与未完成数量，`completedCoverage=completedCount/totalSamples` 展示覆盖率。
- 参考基线失败、评分 ERROR 或任一未完成样本存在时，`qualityStatus=INCOMPLETE`，即使其余样本全部成功也不能宣布整批通过。
- 全部样本完成且端到端全部通过时为 `PASS`，否则为 `FAIL`；空批次为 `INCOMPLETE`。首版不计算综合加权总分。

### 字段

`EvaluationBusinessSummary`：`totalSamples`、`completedCount`、`completedCoverage`、`behaviorPassCount`、`queryExpectedCount`、`executionSuccessCount`、`executionSuccessRate`、`resultMatchedCount`、`resultAccuracyRate`、`endToEndPassCount`、`endToEndPassRate`、`sqlOnlyCount`、`sqlOnlyPassedCount`、`sqlOnlyExecutionViolations`、`wrongClarificationCount`、`baselineErrorCount`、`scoringErrorCount`、`incompleteCount`、`cancelledCount`、`interruptedCount`、`pendingCount`、`qualityStatus`。

`EvaluationBusinessSampleOutcome`：`caseKey`、`mode`、`expectedBehavior`、`actualRoute`、`queryExecuted`、`executionSucceeded`、`sqlValidationPassed`、`resultMatch`、`conditionsMatch`、`explanationMatch`、`baselineError`、`scoringError`、`sampleStatus`。未知或未比较项用 `null` 表示，不伪造 true 或零值。

## 交叉对账与验证

`EvaluationReferencePostgresTest` 在隔离 PostgreSQL 中装载固定核心账本（实付 1095.00 元、成功退款 279.00 元），通过参考查询 MyBatis 路径与同版 V1 `AnalyticsService` 共享指标分别计算，并使用 `EvaluationResultComparison` 相互核对。固定仓库资产 J01 的 `1095.00` 标准也由单元测试回归。该验证只证明确定性对账链路，不代表真实模型通过率。
