# Agent 评测平台第6组验收

2026-12-18，agents-eval 分支，范围为 add-agent-evaluation-platform 的 6.1、6.2、6.3。按 tasks.md 在原工作区顺序执行开发、验证和自查，未创建独立计划或子智能体。

## 交付

- **6.1 报告与对比后端**：新增 `EvaluationReportService`、`EvaluationReportController` 与报告 VO、`EvaluationAuditMapper`、`EvaluationScoreMapper.forRun` 和报告读取 `EvaluationRuntimeService.audits`。
  - `GET /api/admin/evaluation/runs/{id}/report` 汇总标准审核信息、冻结配置快照、经营指标（执行成功率/结果正确率固定分母、端到端、SQL_ONLY、基线/评分错误、取消/中断/未完成、覆盖率）、Faithfulness 适用性与完成率、按 `domain|phase|source` 分开的 RAG 来源成绩及四项指标有效样本数，并返回公式说明。
  - 逐题报告展示参考标准/实际结果、列/行/顺序/截断/条件差异与数值差额、实际 SQL/参数/条件、隔离库 SQL 审计关联、检索排名与过滤原因、逐项召回分子分母（`recallHits/recallTotal`、`precisionHits/precisionTotal`、`firstRelevantRank`）、评分原因与 claims、耗时及全部执行/评分尝试历史。
  - `GET /api/admin/evaluation/reports/compare?base=&target=` 仅在相同标准版本/内容摘要、样本集合、数据快照、asOf/时区、TopK、模式、指标/结构口径与兼容评判配置下计算汇总与逐题差值；其他批次返回不可比原因并保留两套标准审核信息，模型/Embedding/生成提示/知识索引变化列入实验变量变化。
  - 报告与对比均为管理员入口，服务内再次校验权限；不存在任务返回 404，非管理员被拒绝且不读取数据。
- **6.2 后台评测集与任务操作**：在 `frontend/admin` 新增「评测中心」导航与 `EvaluationScreen`，拆分为评测集、任务、逐题报告、批次对比四个入口；新增 `EvaluationDatasetsPanel`、`EvaluationRunsPanel`、`EvaluationSampleCard`、`EvaluationComparePanel`、`evaluation-client.ts`、`evaluation-view.ts`，并扩展 `trade-client` 支持 DELETE/If-Match 与 ProblemDetail issues。
  - 评测集页面支持目录/版本浏览、新建、草稿样本编辑删除、JSON 批量导入预检与确认导入、完整校验、审核发布、复制新口径草稿与待复核标记展示、草稿删除；发布后只读并禁用写操作；写操作期间禁用按钮防止重复提交；服务端字段 issues 可展示并重试。
  - 任务页面支持发布标准选择、`FULL_AGENT`/`RETRIEVAL_ONLY` 两种模式、基线/摘要/asOf/TopK 创建任务、配置快照展示、进度、取消、显式重试、重评分、报告/对比跳转；失败显示原因可再次点击重试，运行状态轮询在离开页面时暂停。
- **6.3 逐题报告与批次对比前端**：报告页展示四项公式、有效分母、业务汇总、Faithfulness 汇总、各来源 RAG 成绩、逐题卡片（标准/实际结果、差额、条件、SQL/参数、审计关联、知识来源命中与原因、N/A/ERROR 原因、评分 claims、尝试历史、耗时）；对比页展示可比/不可比提示、原因、标准审核信息、实验变量变化、汇总差值表与逐题并排卡片及差值芯片；报告请求带代次保护，迟到响应不覆盖当前选择。
- 更新 `docs/agent-evaluation-reporting.md` 作为报告 API 与后台使用说明，并同步 `docs/agent-evaluation-datasets.md`、`docs/agent-evaluation-runtime.md`、`docs/agent-evaluation-scoring.md` 链接。

## 验证结果

- 后端定向：`.\backend\mvnw.cmd -f backend/pom.xml "-Dtest=EvaluationReportServiceTest,EvaluationReportSecurityConfigurationTest,PackageBoundariesTest" test`，18 项通过（报告规则 6、报告权限 2、架构 10）。覆盖 8/10 执行成功与 7/10 结果正确、固定分母、基线/评分错误/取消使整批 INCOMPLETE、四项公式与来源分离、N/A/未标注/审核空标准、审计关联与耗时、同口径可比及新口径不可比、实验变量、历史尝试与非管理员拒绝。
- 后端全量：最终根目录执行 `.\backend\mvnw.cmd -f backend/pom.xml test`，314 项中 235 通过、79 按环境开关跳过，无失败或错误。
- 全量 Spring 上下文与既有回归：开启隔离环境运行 `EvaluationExecutionMySqlMilvusTest`，7 项通过，确认报告 Bean/Mapper 注入不破坏既有链路。
- 前端单元：`pnpm --dir frontend test`，7 个测试套件、39 项通过，涵盖评测客户端 CSRF/If-Match/结构化 issues、报告格式化/公式/差额/导入 JSON 解析与导航权限。
- 前端构建：`pnpm --dir frontend build` 通过，商城与后台均成功生成产物。
- 后台浏览器（Vite + 路由 Mock）：`pnpm --dir frontend exec playwright test --config playwright.evaluation.config.cjs`，5 项通过，覆盖发布后只读、版本复制、导入预检/确认导入与重复点击防护、两种模式、配置快照、取消失败后重试、四项公式、金额差额、知识来源、N/A/ERROR、不完整告警、审核信息、历史成绩、迟到响应不覆盖、不可比提示与可比差值、运营隐藏评测入口；既有 `playwright.workspace.config.cjs` 10 项回归全部通过。
- `openspec validate add-agent-evaluation-platform --strict` 与新增/修改文件尾部空白检查通过。

## 自查

按 java-code-review 由当前主智能体自查，检查权限、报告口径与分母、参考标准/实际结果与审计边界、对比可比条件、秘密字段、性能与测试覆盖。

自查发现并修复：报告生成时 `durationMs` 三元表达式混用基本 `long` 与 `Long` 导致审计回退空指针；重复检索来源记录会重复纳入来源宏平均；示例组件遗漏 `metricText` 导入导致渲染失败；基线错误与评分 N/A/ERROR 告警曾互斥显示；迟到响应场景任务选择在加载时被禁用导致无法切换（已保留切换并用代次忽略旧响应）；任务轮询在 KeepAlive 失活时未暂停（已补 `onActivated/onDeactivated`）。复查相关测试后无未解决阻断问题。

## 限制与剩余事项

- 报告读取会按样本执行审核参考查询以核验标准与实际差额，报告生成耗时随查询样本数增长且未做跨请求缓存；首版面向管理员按需查看。
- 报告响应中的 `qualityStatus` 按当前证据计算并回显在报告与运行摘要副本，未写回 `evaluation_runs.quality_status` 历史字段；任务结束仍保守保持 INCOMPLETE。
- 可比判定要求标准版本、数据快照、TopK、模式、规则/目录版本与评判配置一致；生成模型、Embedding、生成提示与知识索引可变化并显式计入实验变量；Faithfulness 作为辅助诊断，不用于阈值阻断，端到端判定依赖行为/条件/结果并受评分 ERROR 使整批未完成约束。
- 后台浏览器测试使用路由 Mock 验证组件交互与状态，未连接真实后端；真实模型/评判模型、隔离库与 Milvus 的跨模块全量验收留待第 7 组（任务 7.1、7.2）。
- 保持工作区既有未提交改动，本轮未提交 Git；后端测试启动的隔离 MySQL 与 Milvus 容器已恢复停止。
