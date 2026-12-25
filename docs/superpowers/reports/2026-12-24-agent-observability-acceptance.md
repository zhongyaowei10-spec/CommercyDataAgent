# add-agent-observability 验收矩阵（D9 / A01–A11）

日期：2026-12-24 · 分支：main · 执行方式：当前主智能体顺序执行，主智能体自查

## 环境与固定版本

| 项 | 版本 / 状态 |
| --- | --- |
| JDK / Spring Boot | 21.0.13.1 LTS / 4.1.3（未升级） |
| Java OTel API | `io.opentelemetry:opentelemetry-api:1.62.0`（Boot 管理，含 context） |
| Python OTel API | `opentelemetry-api==1.46.1`（显式固定，ragas 0.4.4 兼容） |
| PostgreSQL | 18.7 + pgvector 0.8.7，评测隔离容器 15439，迁移 V001–V019 |
| Langfuse 接收端 | **本机无可用独立实例**；外部网络不可达；其他项目容器保持停止未复用 |

## 验证命令与结果

- `.\backend\mvnw.cmd -o -f backend/pom.xml test`（`COMMERCE_PG_EVAL_IT=true`，JDK 21）：**580 项，0 失败 0 错误，139 跳过**（其他非本组门控未开）。
- `evaluation-worker/.venv/Scripts/python.exe -m pytest -q`：**50 项，49 通过 1 跳过**（Windows 非管理员无法创建符号链接）。
- `python -m unittest scripts/test_langfuse_retention.py`：**3 项通过**。
- `openspec validate add-agent-observability --strict`：**valid**；`git diff --check` 通过。

## A01–A11 矩阵

| 编号 | 场景 | 结论 | 证据与边界 |
| --- | --- | --- | --- |
| A01 | Langfuse 关闭零外发；确定性路径等价 | **通过** | `ObservabilityDisabledTest`、`OtlpMetadataExporterTest.disabledExporterNeverSendsAnything`；关闭无网络客户端与导出线程；业务改动仅在埋点/日志，不改路由与预算。真实 Langfuse 开启等价待 5.3。 |
| A02 | 错密钥、不可达、超时、队列满、flush、日志磁盘失败不增调用且有界 | **通过（本地替身/受控故障）** | Java/Worker `OtlpMetadataExporterTest` 与 `test_otlp_exporter.py` 覆盖 401、超时、队列满、有界 flush；`StructuredRuntimeLoggerTest.logWriterFailureDoesNotPropagateToBusinessOrRecurse` 覆盖日志写失败。 |
| A03 | 11 节点、分支、INITIAL/TOOL 检索、重复节点、异常 finally | **通过** | `AgentGraphObservabilityTest`、`ModelGenerationObservabilityTest`、`RetrievalAndExecutionObservabilityTest`；内存 `ObservationRecorder` 记录路径/序号/父子/ERROR 关闭；真实 Langfuse 端展示待 5.3。 |
| A04 | Tool 批准/拒绝/空召回/无新证据、修复成功/耗尽、SQL_ONLY/比较查询 | **通过** | `ToolAndRepairObservabilityTest`、`RetrievalAndExecutionObservabilityTest`、`ExecuteRetrievalToolServiceTest` 16 项与 `ChatAgentWorkflowTest` 7 项核心循环回归；计数与业务状态机不变。 |
| A05 | 两请求交错不串 trace/MDC；Java CLIENT 与 Worker SERVER 父子一致 | **通过（跨进程本地替身）** | `ObservationContextTest`、`test_observability.py` 异步交错；`RagasClientPropagationTest` + `test_cross_language_observability.py` 验证 55 字符 W3C traceparent、父子 ID 与安全新 root。真实 Langfuse UI 关联待 5.3。 |
| A06 | HTTP200 ERROR 不伪装通过、N/A 不标异常；取消/迟到/重评分语义 | **通过** | `RagasClientPropagationTest`、`test_cross_language_observability.py` 记录 `commerce.score.status=ERROR`；真实 PG `EvaluationRunPostgresTest` 7 项覆盖取消、迟到、中断、重试、重评分幂等。 |
| A07 | 默认日志/OTLP 载荷/自动框架事件/异常 cause 零秘密；DEBUG 不泄漏 | **通过** | `ObservabilityLeakProbeTest`、`StructuredLogEncoderTest`、`StructuredRuntimeLoggerTest`、`test_observability.py`、`DebugAuthorizationAndBodyTest`；固定探针 `SECRET_PROBE_71cd` 在问题、知识、SQL、模型输出、header、cause 与自动事件中零命中。 |
| A08 | 仅审核合成 manifest 命中且 session 有效允许正文；永禁字段零采集 | **通过（规则与投影；真实发送禁用）** | `DebugAuthorizationAndBodyTest` 5 项、`DebugSessionServiceTest` 2 项；过期/撤销/篡改/保留集/线上/伪造头全部拒绝；正文真实发送与独立调试项目删除演练因 5.2 未通过而保持禁用。 |
| A09 | 14 天/1GiB、24h DEBUG、30 天元数据、7 天正文机制验证 | **部分通过** | Java `LogRetentionServiceTest` + Worker `test_log_retention.py` 覆盖 14 天/容量/租约/错误目标；`scripts/langfuse-retention.py` 3 项覆盖项目白名单与 dry-run。**真实 Langfuse 30 天元数据与 7 天正文删除未验证（5.2/6.3 未完成）**，不把 Docker console 容量上限称为 14 天删除。 |
| A10 | 追加迁移旧 NULL 兼容、旧结果/规则/评分不变、审计失败不吞 | **通过（真实 PG）** | `V018`、`V019` 追加可空列/表；`ObservabilityTraceLinkPostgresTest` 在真实 PG 验证旧 NULL 可读、独立 trace、外部 trace 删除不级联；`EvaluationMigrationPostgresTest` 与 `EvaluationRunPostgresTest` 通过。 |
| A11 | 独立 Langfuse 实例真实 Java+Worker 元数据包体读取核验 | **未验证** | 本机无独立可用接收端，外部网络不可达；按 D9 不以上述本地 HttpServer 替身冒充真实 Langfuse。5.3 保持未完成。 |

## 未验证与阻断

1. 5.2、5.3、6.3 保持未完成：真实接收端版本、OTLP 鉴权/属性兼容、项目级保留与官方删除 API、独立调试项目隔离与删除证据均无法在离线环境验证；因此正文采集保持禁用。
2. 商城 PG 门控测试（139 项跳过）非本组范围，未开启；本组相关评测真实 PG 集成已全开并通过。
3. 既有测试夹具 `PgEvaluationTestSupport` / `EvaluationMigrationPostgresTest` 原先同时扫描 demo seed 与结构迁移，与商城 `V015` 重号；已调整为只扫描结构迁移并显式补入 `V004__demo_seed.sql` 基础账户种子，未改动生产迁移历史。
