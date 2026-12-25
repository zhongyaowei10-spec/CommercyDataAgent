# Agent 执行观测与运行日志

版本 v0.1 · 2026-12-24（第 1 组：契约、关联与安全基础）

本文记录 `add-agent-observability` 的实际依赖版本、接收端边界、关联标识与字段白名单。观测默认关闭外发；商城、Agent、正式数据库审计与评测结论均不以 Langfuse 可用为前提。

## 1. 实际依赖与接收端版本

| 组件 | 固定版本 | 来源与用途 |
| --- | --- | --- |
| Java / Spring Boot | JDK 21.0.13.1 LTS、Spring Boot 4.1.3 | 现有技术栈，未升级 |
| Java OTel API | `io.opentelemetry:opentelemetry-api:1.62.0`（含 `opentelemetry-context:1.62.0`） | Boot 4.1.3 依赖管理；仅用于 `Context`、`Scope`、`W3CTraceContextPropagator` 与关联载体 |
| Python OTel API | `opentelemetry-api==1.46.1` | 由 `ragas==0.4.4` 传递引入，现显式固定为 Worker 直接依赖；用于 `contextvars` 之外的 W3C 传播协议兼容 |
| Langfuse 接收端 | **本轮已启动隔离 Langfuse 4.94.0，健康及项目鉴权通过，完整验收尚未通过** | 由用户已有独立实例或外部服务提供；默认 Compose 无 `depends_on`，不启动或复用其他项目服务 |

**离线环境约束（如实记录）**：本机 Maven Central、PyPI 与 Langfuse 站点均不可达。本地 Maven 仓库另有 OTel SDK/OTLP exporter 1.43.0，与 Boot 管理的 API 1.62.0 版本不一致，因此**未引入**，避免全局 SDK/API 混用；Python 本地仅有 API，无 SDK 与 OTLP exporter。可选导出器的真实实现与保留验证留待第 5 组在依赖齐备或受控实现后完成，不得以内存 exporter 冒充真实接收端。

### 目标 OTLP 兼容约定（待真实实例验证）

- 接收端路径由运维配置，约定为独立 Langfuse 实例的 OTLP traces 端点（常见形式 `https://<host>/api/public/otel/v1/traces`）；禁止由用户请求指定。
- 鉴权凭据来自 `COMMERCE_OBSERVABILITY_LANGFUSE_PUBLIC_KEY` / `SECRET_KEY` 等受控环境变量，不写入请求头、日志或报告；按 Langfuse OTLP 通用约定使用 Basic 组合 public/secret key，实际鉴权方式以第 5.3 组所连实例版本为准。
- TLS 校验默认开启；仅隔离本机调试时允许显式 `allow-insecure-http=true` 且主机为 loopback，不接受非 loopback 明文 HTTP、URL 内嵌凭据或 query。
- 属性映射以 `commerce.*` 安全元数据与标准 `gen_ai.*` 的安全子集为出口白名单；默认不发送 `langfuse.trace.input/output` 等正文字段。发送前过滤规则见第 5 节。

## 2. 默认关闭与配置门禁

`application.yml` 中 `commerce.observability.langfuse.enabled` 默认 `false`；Worker 对应 `COMMERCE_OBSERVABILITY_WORKER_LANGFUSE_ENABLED` 默认 `false`。

`LangfuseEndpointPolicy` 在启动与导出前统一裁决：

| 状态 | 条件 | 行为 |
| --- | --- | --- |
| `DISABLED` | `enabled=false` | 不创建 exporter，不访问端点，本地关联与日志照常 |
| `CONFIG_INVALID` | 开启但缺端点/凭据、非 HTTPS、凭据含控制字符或有界参数越界 | 禁用导出，仅记录受控原因码告警，主业务继续 |
| `ENABLED` | 运维受控配置且全部校验通过 | 允许后续受控导出器初始化（导出实现属第 5 组） |

有界默认：队列 512 spans、批量 128、调度 3 秒、单次超时 2 秒、关闭 flush 最多 3 秒；配置范围由 `LangfuseEndpointPolicy` 限制，不接受无界值。

验证命令（JDK 21，仓库根目录）：

```bash
export JAVA_HOME="C:/Users/wodoux/.jdks/jdk-21.0.13.1+2"
./backend/mvnw.cmd -o -f backend/pom.xml test -Dtest=LangfuseEndpointPolicyTest,ObservabilityDisabledTest
```

已验证：`ObservabilityDisabledTest` 确认关闭或配置无效时 Spring 上下文正常启动、存在本地关联组件且不存在任何 Otlp/Exporter Bean；`LangfuseEndpointPolicyTest` 覆盖缺配置、非 loopback HTTP、URL 内嵌凭据、凭据换行与有界上限，且不回显秘密。

## 3. 关联标识与生命周期

| 字段 | 来源与范围 |
| --- | --- |
| `requestId` | HTTP 入口由服务端安全随机生成，通过 `X-Request-Id` 响应；不采信用户原值 |
| `traceId` / `spanId` | OTel 执行上下文，每次进入 `ObservationContext.start` 生成独立 `spanId`；默认创建新 root trace |
| `traceparent` | W3C `00-<32hex>-<16hex>-<2hex>`；仅在受控内部来源白名单命中且格式合法时提取，否则拒绝并新建 root |
| `conversationId` | 内部会话标识，只用于受控元数据，不带用户名 |
| `agentRunId` / `turnId` | 现有 Agent 运行与保存后轮次标识 |
| `evaluationRunId` / `sampleId` / `attemptId` | 评测协议既有任务、样本与尝试标识 |
| `retryOf` / `sourceAttemptId` | 显式重试或重评分关联原轮/原尝试，不覆盖旧记录 |

- 所有标识经 `ObservationIdRules` 严格校验（最长 100 字符，仅 `[A-Za-z0-9][A-Za-z0-9_.-]*`；traceId/spanId 为非全零小写十六进制）。
- `TraceContextCarrier` 为可序列化载体，**不持有活 Context/Span**，不进入模型输入或持久化 Graph 状态；`ObservationContext` 在进入时写入 MDC 与 OTel Context，退出时在 `finally` 关闭 scope 并恢复原 MDC。
- 遥测运行时刻与耗时取真实系统时钟与单调时钟，不使用评测冻结 `Clock`；观测包与 Worker 模块均不引用 `Clock` 或 `commerce.evaluation.clock`。
- 载体不进入模型输入或持久化 Graph 状态：`ObservationContextTest` 对 `AgentRunState`、`ScoreRequest` 的字段作结构断言，Worker `ScoreRequest` 严格协议拒绝扩展字段。
- Python Worker 使用 `contextvars` 承载对应关联，在 `finally` 中清理，避免并发样本串号；`Correlation` 的 camelCase 业务字段与 snake_case 属性有显式映射。
- 跨语言父子上下文在 RagasClient 与鉴权后 Worker 间通过 `traceparent` 传递（第 4.1 组接入），评分 JSON 协议与 Bearer 鉴权保持不变。

已验证：`ObservationIdRulesTest`、`ObservationContextTest`、`RequestCorrelationFilterTest` 与 Worker `test_observability.py` 覆盖异常/finally 清理、两请求/两异步任务交错、不可信 ID 与换行、缺头/非法头、固定 W3C 向量互通与服务端 `X-Request-Id`。测试中修复了新作用域未清理上层残留业务 ID 的 MDC 串号缺陷。

## 4. 安全字段与出口过滤

采用显式白名单投影（`ObservabilityProjection` 与 Worker `observability.py` 同源），不先序列化完整运行对象再删字段；哈希不构成任意正文外发许可。

### 日志公共字段（白名单）

| 字段 | 含义 |
| --- | --- |
| `timestamp` / `service` / `environment` / `level` | 真实 UTC 时间、服务名、环境、级别 |
| `event` / `outcome` / `durationMs` / `errorCode` | 静态事件名、受控结果、单调耗时、受控错误码 |
| `requestId` / `traceId` / `spanId` | 服务端请求标识与 OTel 关联标识 |
| `conversationId` / `agentRunId` / `turnId` | 会话、Agent 运行与轮次 |
| `evaluationRunId` / `sampleId` / `attemptId` / `retryOf` / `sourceAttemptId` | 评测任务、样本、尝试与重试来源 |
| `nodeName` / `nodeInvocationIndex` / `route` / `phase` / `status` / `reasonCode` | Graph 节点、序号、路线、阶段与受控状态 |
| `version` / `spaceId` / `releaseVersion` / `schemaVersion` / `retrievalSource` / `retrievalDomain` / `retrievalMethod` / `k` / `resultCount` | 版本与检索安全元数据 |
| `modelCallCount` / `generationCount` / `toolRoundCount` / `toolCallCount` / `repairCount` / `usageInputTokens` / `usageOutputTokens` | 调用次数与实际用量（缺失保持缺失，不写零或估算） |
| `metricId` / `metricVersion` / `engineVersion` / `judgeConfigHash` / `scoreStatus` | 评分受控元数据 |
| `message` / `errorType` / `stackFrames` | 静态模板或受控摘要；安全栈帧仅异常类与应用类名/方法/行号 |

导出属性使用 `commerce.*` 安全属性与 `gen_ai.operation.name`、`gen_ai.system`、`gen_ai.request.model`、`gen_ai.usage.input_tokens`、`gen_ai.usage.output_tokens` 白名单；`http.url`、`http.request.header.*`、`db.statement`、`db.query.text`、`gen_ai.prompt*`、`gen_ai.completion*`、`messaging.*`、`url.full`、`server.address` 等自动框架事件一律剔除。

### 禁止与降级

- 默认禁止：完整问题、回答、提示词、知识正文、SQL 与参数、结果行、个人资料、凭据、参考答案/参考 SQL、隐藏评测标签、失败候选、原始 Tool 参数、内部推理、任意异常 message 与 cause 正文；Worker `SafeJsonFormatter` 只放行静态事件名，其余第三方日志正文折叠为 `worker.log`。
- 单条事件上限 16KiB，`message` 上限 512 字符，安全栈帧最多 8 帧；拒绝控制字符与换行注入，不写 HTTP query 或连接串。
- 白名单外字段、控制字符、超长、非有限数值或不可序列化对象触发 `RedactionFailure` / `RedactionError`，编码器只输出 `event=observability.redaction_failed, outcome=REJECTED, errorCode=<受控码>`，不旁路写原始内容。

泄漏探针验证（Java `ObservabilityLeakProbeTest` 与 Worker `test_observability.py`）：在问题、知识、SQL 参数、模型响应、HTTP 头、异常 cause 与自动框架事件中放置 `SECRET_PROBE_71cd`，两侧日志与导出载荷均为零命中；同时验证单行 JSON、长度上限、异常安全栈帧与脱敏失败关闭。

## 5. 运行日志、后台限频与保留

### 部署模式与卷

Java 由 `logback-spring.xml` 写单份 `commerce-dataagent.jsonl`（活动文件 20MiB，归档预算 950MB），控制台仅保留 WARN+ 有限摘要；Worker 由 `install_logging()` 写 `commerce-evaluation-worker.jsonl`（`RotatingFileHandler` 20MiB），控制台同样只保留故障摘要。两者均使用 `StructuredLogEncoder` / `SafeJsonFormatter` 单行 JSON，不双写完整日志。Compose 将二者日志写入独立 `log-data` 卷，与 `media-data`、`postgres-data` 分离，Docker  console 自身限制 `max-size=1m, max-file=2`。

开发可用 `--spring.profiles.active=stdout-json` 输出完整 stdout JSON，但保留由运行环境负责，**不声称满足部署验收**。

### 保留上限与 DEBUG 租约

`LogRetentionService`（Java）与 `cleanup_logs()`（Worker）在启动及每小时执行：14 天最大年龄优先清理，超过每服务 1GiB 总量时按 90% 预算先清最旧归档，为活动文件与单条日志预留空间；只处理约定前缀的本服务归档，拒绝符号链接、错误卷目标与其他项目文件，清理失败记录受限告警且不抛给主业务。受控运维入口：

```bash
python scripts/rotate-logs.py --directory /var/lib/commerce/logs --dry-run
```

DEBUG 默认关闭。`COMMERCE_LOG_DEBUG_LEASE_UNTIL` 为 ISO-8601 UTC 到期时间，最长 24 小时由受控运维保证；重启按同一到期时间裁决、不续期，只降低 `com.commerce.dataagent` 与 Worker 允许类别阈值，不关闭白名单、不自动启用第三方输入输出日志。

### 后台故障限频与排障

`EvaluationRunJob` 捕获控制库异常时调用 `FailureThrottle`：首次 `job.failure_first` WARN，同类持续故障每 60 秒最多输出一次 `job.failure_summary`（附 `failureCount`、`windowSeconds`），恢复输出 `job.recovered` INFO（附 `affectedSeconds`）；空闲轮询不刷屏，原领取与重试语义不变。排障时按 `event=job.failure_first|job.failure_summary|job.recovered` 与 `requestId`/`traceId` 检索，错误码固定为 `CONTROL_DB_UNAVAILABLE`，不含异常正文或凭据。

已验证：Java 第 2 组 33 项（含日志写失败降级、级别分级、首次/汇总/恢复、时间与容量清理、错误目标拒绝）与 Worker 44 项通过、1 项跳过（Windows 非管理员会话无法创建符号链接，该分支在具备特权的环境验证）。

## 6. Graph、模型、检索与循环观测

### 节点与层次

`AgentGraphConfiguration` 包装 11 个实际节点（`loadContext`、`recognizeIntent`、`resolveTask`、`retrieveKnowledge`、`delegateSqlAgent`、`executeRetrievalTool`、`validateSql`、`prepareSqlRepair`、`executeQuery`、`composeAnswer`、`saveTurn`），每轮以 `graph.turn` 根 span 包裹，节点 span 为其子 span；条件边在原决策之后追加 `branch.decision` 事件，不新增路由判断。同名节点每次调用独立 span 与 `commerce.node.invocation_index`，异常时 `markError("NODE_EXECUTION_FAILED")` 并在 finally 关闭 scope。业务上的 CHAT、CLARIFY、MISSING_DATA 记为 `COMPLETED/REJECTED` 而非 OTel ERROR。

各节点安全属性按实际运行状态提取：加载/重试/版本、意图/输出偏好、路线/待补字段、检索来源与命中数、委派阶段与计数、Tool 调用数、校验码/目标/下一步、修复计数、执行行数/截断/状态、答案状态、保存后的 turnId。span 名均为静态模板，不含用户问题、订单号或工具原始参数。

### 模型、检索与执行

- `StructuredModelClient.call` 在实际 HTTP 模型调用处产生唯一 `model.generation`（kind `GENERATION`），属性仅含 `gen_ai.operation.name`、`gen_ai.system`、`gen_ai.request.model` 与受控结果/错误码；供应商未暴露 usage 时保持缺失，不写零或估算；业务正文照常返回，遥测零正文。
- `SqlAgentService.prepareContext` 在委派内部真实调用点记录 `retrieval.initial.business` 与 `retrieval.initial.schema`，含 `source=INITIAL`、`domain`、`space.id`、`release.version/schema.version`、`result.count`；失败码 `RETRIEVAL_UNAVAILABLE`。
- `SqlExecutionService.executeOne` 分别记录 `sql.query.current` 与 `sql.query.comparison`，含行数、截断、耗时与受控 SQLSTATE；`SQL_ONLY` 路线实际零执行，数据库错误不写 SQL 正文。

### Tool 与有限修复

`ExecuteRetrievalToolService` 记录 `tool.review`（REQUESTED/ALLOW/REJECT，仅白名单工具名计数，未知名统一归 UNKNOWN，不回显原始字符串）、`tool.BUSINESS` / `tool.SCHEMA` 实际执行子 span（`source=TOOL`、空间/版本、新增证据数、OK/EMPTY/FAILED）与 `tool.terminated` 受控终止原因；空召回 EMPTY 与审核拒绝 REJECT 不混淆。

`ValidateSqlService` 与 `PrepareSqlRepairService` 只输出只读投影事件 `sql.validation`、`sql.repair.prepared`，含 `commerce.reason.code`、`commerce.status`、`commerce.phase`、`commerce.repair.count`，不复制 `previousCandidate`、候选哈希或 `validationFeedback` 全文。现有模型 3 / Tool 2 / 修复 1 等预算与业务状态机完全不变。

已验证：`AgentGraphObservabilityTest`、`ModelGenerationObservabilityTest`、`RetrievalAndExecutionObservabilityTest`、`ToolAndRepairObservabilityTest` 共 22 项通过，且与 `ChatAgentWorkflowTest`、`ExecuteRetrievalToolServiceTest` 等既有核心循环回归一致。

## 7. 跨语言评分与正式审计关联

### Java CLIENT 到 Worker SERVER

`RagasClient` 仅追加 W3C `traceparent` 请求头与 `ragas.score.client` CLIENT span，不传 baggage、Cookie、用户名或数据库凭据；`ScoreRequest` / `ScoreResponse` 的 10/13 个字段、协议版本与 Bearer 鉴权不变。鉴权后的 Worker 在严格协议解析后建立 `correlation_scope`，将合法父上下文映射为 `ragas.score` SERVER span（`traceId` 与 Java 一致、`parentSpanId` 为 Java CLIENT spanId），并以 `commerce.score.status` 明确记录 HTTP200 下的 `ERROR` / `NOT_APPLICABLE`，不伪装成功。非法或缺失头建立安全新 root，评分仍按原规则执行。

### 数据库可空关联与事务边界

追加迁移 `V018__observability_trace_links.sql`，为 `commerce.agent_turns`、`evaluation.evaluation_runs`、`evaluation.evaluation_attempts` 增加 `trace_id VARCHAR(64) NULL`；历史行保持 NULL，旧结果、规则版本、已校验 SQL 审计与评分仍按原权限读取，外部 trace 删除不级联删除 PG 记录。

写入全部经 MyBatis 与原持久化同事务：`AgentConversationMapper.insertTurn`、`EvaluationRunMapper.insert`、`EvaluationAttemptMapper.insert` 与 `EvaluationAttemptMapper.setTraceId`（条件 `trace_id IS NULL`，防迟到覆盖）；审计失败仍按原事务失败，不被观测吞掉。执行尝试与评分尝试在 `EvaluationExecutionService` / `EvaluationRunService.scoreAttempt` 中各自打开独立 root 关联，因此显式重试与重评分各有独立 trace，不覆盖旧成绩；`RETRIEVAL_ONLY` 不产生虚构生成或 SQL 执行。

已验证：Java `RagasClientPropagationTest` 与 Worker `test_cross_language_observability.py` 验证父子上下文与协议不变；真实 PG 门控 `COMMERCE_PG_EVAL_IT=true` 运行 15 项全过（`ObservabilityTraceLinkPostgresTest`、`EvaluationRunPostgresTest`、`EvaluationMigrationPostgresTest`、`EvaluationDatasetPostgresTest`、`EvaluationReferencePostgresTest`），覆盖旧 NULL 兼容、独立 trace、状态计数与重试/重评分幂等。同时修正既有评测夹具 `PgEvaluationTestSupport` 与 `EvaluationMigrationPostgresTest` 对 demo seed 目录的扫描（其 `V015` 与商城 `V015` 重号），未改动生产迁移历史。

## 8. 可选有界 OTLP 导出与保留

Java `OtlpMetadataExporter` 与 Worker `OtlpMetadataExporter` 默认关闭，仅在 `LangfuseEndpointPolicy` 判定 `ENABLED` 时创建有界队列与后台线程；关闭或配置不合法时零外发、不创建网络客户端。启用后只发送白名单前缀（`graph.`、`model.`、`retrieval.`、`tool.`、`sql.`、`ragas.`、`branch.`）的 span，属性再次经 `filterExportAttributes` 过滤，使用 Basic 鉴权向受控 OTLP traces 端点发送 JSON；商城 HTTP 请求不进入导出队列，导出器自身请求不产生 span、不递归。

有界默认：队列 512 spans、批量 128、调度 3 秒、单次超时 2 秒、关闭 flush 最多 3 秒；均受配置上下界约束。队列满、401/403、超时或端点不可用时仅递增 `dropped` 并每 60 秒输出一次受限告警 `observability.export_dropped`，业务调用不阻塞、不重试。自检 `selfCheck()` 返回 `state`、`sent`、`dropped`、`lastErrorCode`、`queueSize`，不输出端点或凭据，不伪报已连接。

已验证：Java `OtlpMetadataExporterTest` 与 Worker `test_otlp_exporter.py` 覆盖关闭零外发、元数据上报与秘密过滤、401、超时、队列满与关闭不阻塞。

## 9. 未验证功能与阻断（离线环境）

- **5.2 / 5.3 保持未完成**：本机无可用独立 Langfuse 实例（仅存在其他项目的已停止容器，按 D1 不启动或复用），外部网络不可达。实际接收端版本、OTLP 属性兼容性、项目级保留配置与官方删除 API 均未验证；因此合成正文调试不得开启。已提供 `scripts/langfuse-retention.py` 作为受控运维入口（默认 dry-run、项目白名单、路径白名单、重入与失败状态），3 项边界测试通过，但**不替代真实接收端验收**。
- 未引入与 OTel API 1.62.0 匹配的 Java SDK/exporter；当前 OTLP/HTTP 传输由上述有界受控客户端实现，真实 Langfuse 协议互通待 5.3 验证。
- **6.3 保持未完成、正文采集始终禁用**：已实现 `DebugAuthorizationRules` 不可变审核 manifest（精确绑定样本/版本/基线/知识空间/内容摘要、最长 24 小时 session、保留集与线上上下文拒绝、伪造请求头拒绝）、`SyntheticBodyProjection`（16KiB/字段、64KiB/快照、永禁字段整份取消）与 `DebugSessionService` + `V019` 授权元数据审计（不含正文）。但正文真实发送、到期删除与独立调试项目隔离需在 5.2 真实接收端能力通过后才可演练，因此生产 `debugSessionService` 的 `bodyExportReady=false`，所有正文授权请求返回 `BODY_EXPORT_NOT_READY`。已验证 `DebugAuthorizationAndBodyTest` 5 项与 `DebugSessionServiceTest` 2 项。


## 2026-12-25 真实接收端续验

隔离项目 `commerce-observability-acceptance`，接收端固定为 Langfuse 4.94.0（Web/Worker），ClickHouse 26.3.62.3；独立 PostgreSQL、Redis 和对象存储，不复用 DataAgent 服务。凭据只存本机忽略目录，不进入报告。

官方实际 OTLP 地址为 `/api/public/otel/v1/traces`，此前文档中的 `otlp` 路径返回 404。Java/Python 批次须携带 resource 服务标识、scope 和 `x-langfuse-ingestion-version: 4`；HTTP 200 仅表示受理，必须核对接收端 `events_core` / `events_full`。模型调用额外写受控 `langfuse.observation.type=generation`，仍无正文属性。

保留工具现先检查密钥实际所属项目，拒绝远端明文、URL 凭据和重定向；删除响应只记录 `ACCEPTED`，不将其标成后台清理完成。生产保留仍未验收，不可启用正文。

真实演练的 45 天前合成观测经过 DELETE 后查询表中已移除，但原始 OTLP 对象仍在存储中。不能以查询结果为空证明物理清除；需核实该固定版本的原始对象保留/清理机制及最长完成时间，再完成 5.2 / 6.3。当前正文门禁继续 `BODY_EXPORT_NOT_READY`。没有发送任何真实用户正文或合成正文。

官方参考：[OTLP 接入与版本迁移](https://langfuse.com/integrations/native/opentelemetry/migration-to-v4)、[数据删除](https://langfuse.com/docs/administration/data-deletion)。详细证据见 `docs/superpowers/reports/2026-12-25-agent-observability-live-followup.md`。
