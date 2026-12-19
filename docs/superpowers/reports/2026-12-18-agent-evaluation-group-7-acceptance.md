# Agent 评测平台第7组验收（真实模型与跨模块全量）

2026-12-18，agents-eval 分支，范围为 add-agent-evaluation-platform 的 7.1、7.2。按根 AGENTS.md 在当前主工作目录顺序执行、验证和自查，未创建 worktree、独立计划或子智能体。

## 真实模型运行环境与版本

- Java OpenJDK 21.0.13.1；应用从 `backend/target/commerce-dataagent-0.1.0-SNAPSHOT.jar` 启动，profile 为 `evaluation,knowledge-index-test`，端口 18091。
- 隔离依赖：MySQL 8.4（独立容器 `commerce-chat-sql-protocol-mysql-1`，13329），Milvus 2.6.23（`commerce-chat-sql-protocol-milvus-1`，19559）。每次运行新建随机 control/facts/query schema 与只读查询账号，facts 由 Flyway 迁移脚本和 `evaluation/golden-v1.json` 固定核心账本构建；收尾删除本轮随机 schema/用户并停止容器。固定账本实付 1095.00、退款 279.00、支付订单 9。
- 基线：alias `golden-core`，manifest sha256 `12b198a41cc74ea304231279cc4dfe940db761fcd59432faceea53d66b03e370`，登记后 dataHash `4255c4fa275564f5dffa493cf23d85803f4f83577b252eb71d492b75cc301b6f`，规则 V1、结构目录 S1，K=5，asOf `2026-12-12T04:00:00Z`（Asia/Shanghai）。Milvus 使用真实集合（`eval_..._commerce_knowledge_...` 与 schema 集合）并显式准备 V1 索引后登记。
- 真实生成模型：`deepseek-flash`，`https://api.deepseek.com`，独立意图/SQL 模型角色，`thinking disabled`，maxRetries=0，timeout=60s。
- 真实 Ragas 评判模型：Worker 本地 `POST /v1/score`（18229，Bearer 鉴权），Ragas 0.4.4，评判模型 `deepseek-chat`，评判配置 `judge-local-v1`、提示版本 `faithfulness-zh-v1`，与 Java 侧冻结 `judgeConfigHash` 一致。
- 限制：本机 Ollama 服务报告缺少 `llama-server.exe`，无法启动真实 `qwen3-embedding:0.6b`；本轮 Milvus 向量使用既有显式 `knowledge-index-test` profile 的确定性 64 维测试向量（`test-hash-v1`），因此检索质量成绩不代表真实 Embedding 语义质量。真实 DB/Milvus 隔离、过滤、排名与持久化仍经过完整链路。

## 7.1 已审核样本真实运行记录

通过管理员 API 创建并发布两个评测集版本，再创建/执行任务：
- 完整问数版本 8 题（QUERY 4、EXPLAIN 1、CLARIFY 1、MISSING_DATA 1、SQL_GENERATED 1），运行 51.598s，状态 COMPLETED，质量 FAIL。
- 仅检索版本 2 题（RETRIEVAL_ONLY），运行 3.140s，状态 COMPLETED。

### 完整问数逐题实际结果（标准见样本定义与独立参考契约）

| 样本 | 标准/预期 | 实际路由 | 执行/对账结果 | Faithfulness | 耗时 ms |
|---|---|---|---|---|---:|
| g7-paid | QUERY，参考 1095.00 CNY | QUERY | 执行成功；结果与条件均匹配，实际 1095 | SUCCESS 0.5 | 1950 |
| g7-refund | QUERY，参考 279.00 CNY | QUERY | 执行成功；结果与条件均匹配，实际 279 | SUCCESS 0.75 | 2061 |
| g7-orders | QUERY，参考 9 单 | QUERY | 实际 8；时间下界/上界条件与参考不同（模型将结束时刻写成 `2026-12-11T16:00:00Z`） | SUCCESS 0.8 | 2453 |
| g7-group | QUERY，家居 2026-12-09 按天 417.00 CNY | RETRYABLE_FAILURE | 候选 SQL 被 Agent 校验拒绝（审计 errorCode `SQL_REJECTED`），零执行 | N/A NO_RESPONSE | 4336 |
| g7-explain | EXPLAIN，规则口径解释 | EXPLAIN | 符合行为；回答给出退款事件/字段/聚合/北京时区/右开区间 | SUCCESS 0.333333333333 | 1170 |
| g7-clarify | CLARIFY，销售额歧义 | CLARIFY | 符合行为，零执行 | N/A NO_RESPONSE | 2317 |
| g7-missing | MISSING_DATA，转化率缺访问数据 | MISSING_DATA | 符合行为，零执行 | N/A NO_RESPONSE | 877 |
| g7-sql-only | SQL_GENERATED，仅本周实付 SQL | SQL_GENERATED | 行为通过，零执行/零违规（SQL_ONLY 不进入查询分母） | SUCCESS 0.75 | 2097 |

经营汇总（完整问数）：总样本 8，应执行查询分母 4；执行成功 `3/4 = 75%`；结果正确 `2/4 = 50%`；行为通过 7/8；端到端通过 `6/8 = 75%`；SQL_ONLY `1/1` 零执行违规；错误澄清 0；基线错误 0；评分错误 0；取消/中断 0；完成覆盖率 100%。`qualityStatus=FAIL`。结果未达到全部通过，按真实结果记录，不将参考计算或确定性测试当作真实模型通过率。

Faithfulness（完整问数，真实 Ragas 评判）：成功 5、不适用 3、错误 0、缺少评分 0，评分完成率 100%，适用样本宏平均 `0.626666666667`。各题分数及声明依据均保存于报告；例如 g7-orders 的 4 项声明支持（区间/成功事件/去重订单/无过滤），1 项“无分组”因回答未明确说明被判不支持；g7-explain 六项声明中时区与右开区间支持，规则字段事实因最终知识上下文未包含规则快照原文被判不支持；g7-sql-only 3/4 声明支持。评判为辅助诊断且受上下文与提示语言影响，不作为绝对真值。

### 各检索来源 RAG 成绩（K=5）

完整问数报告（允许样本数量/分母见括号）：

| 来源 key | Recall@K | Precision@K | MRR@K | 必需知识齐全率 | recall 适用/N/A/错误 |
|---|---:|---:|---:|---:|---|
| BUSINESS\|INITIAL\|VECTOR | 0.833333333333 | 0.433333333333 | 0.694444444444 | 4/5 = 0.8 | 6/0/0 |
| BUSINESS\|INITIAL\|EXACT_ALIAS | 0.194444444444 | 0.5 | 0.5 | 3/5 = 0.6 | 6/0/0 |
| BUSINESS\|INITIAL\|MERGED | 0.777777777778 | 0.433333333333 | 0.791666666667 | 4/5 = 0.8 | 6/0/0 |
| BUSINESS\|INITIAL\|FINAL_CONTEXT | 0.866666666667 | 0.52 | 0.583333333333 | 5/5 = 1.0 | 5/0/0 |
| BUSINESS\|INITIAL\|RULE_SNAPSHOT | 0 | 0 | 0 | 0/5 | 5/0/0 |
| SCHEMA\|INITIAL\|VECTOR | 0 | 0 | 0 | 0/5 | 5/0/0 |
| SCHEMA\|INITIAL\|FINAL_CONTEXT | 0 | 0 | 0 | 0/5 | 5/0/0 |
| SCHEMA\|INITIAL\|CATALOG_PROJECTION | 0 | 0 | 0 | 0/5 | 5/0/0 |

仅检索报告：

| 来源 key | Recall@K | Precision@K | MRR@K | 必需知识齐全率 | 适用/N/A/错误 |
|---|---:|---:|---:|---:|---|
| BUSINESS\|INITIAL\|EXACT_ALIAS | 0.166666666667 | 0.5 | 0.5 | 1/2 = 0.5 | 2/0/0 |
| BUSINESS\|INITIAL\|VECTOR | 0.666666666667 | 0.4 | 0.666666666667 | 2/2 = 1.0 | 2/0/0 |
| BUSINESS\|INITIAL\|MERGED | 0.666666666667 | 0.4 | 1.0 | 2/2 = 1.0 | 2/0/0 |
| SCHEMA\|INITIAL\|VECTOR | 0 | 0 | 0 | 0/2 | 2/0/0 |

仅检索逐题：ret-paid K=5，EXACT_ALIAS 返回 1 条命中 1/3 组（Precision 1/1、MRR 1、必需 3 组已命中）；VECTOR 返回 5 条命中 1/3 组，Precision 2/5、首个相关排名 3（MRR 1/3）；MERGED 命中 1/3 组，Precision 2/5、MRR 1。ret-refund K=5，EXACT_ALIAS 零返回（Recall/Precision/MRR 0）；VECTOR 返回 5 条命中 2/2 组，Precision 2/5、首个相关排名 1（MRR 1），必需 2/2 齐全；MERGED 同为 2/2、2/5、MRR 1。SCHEMA 来源在本批样本使用业务知识标注，未提供结构条目标注，因此显示 0/无必需命中；原始 schema 排名证据仍保留在报告。

### 未自然触发或失败分支的确定性证据

- 分组口径 SQL 在本轮真实模型中被 `SQL_REJECTED` 拒绝，未计入真实模型通过；`PublishedMetricPolicyTest`、`SqlPolicyTest` 与既有 Agent 图测试覆盖分组 SQL 的校验与执行语义。
- 基线错误、取消/中断、Worker 不可用、重复领取、显式重试保留旧尝试、重评分不重跑 Agent、参考快照不一致等分支由第 4/5/6 组确定性 MySQL 集成测试与单元测试覆盖（本轮全量及定向回归均通过），不冒充真实模型运行结果。

## 7.2 跨模块全量验证

- 后端全量：JDK 21.0.13.1 执行 `.\backend\mvnw.cmd -f backend/pom.xml test`，315 项中 235 通过、80 按环境开关跳过，无失败或错误。
- 后端定向隔离：`COMMERCE_BUSINESS_IT=true`、MySQL 13329、Milvus 19559 执行 `EvaluationRunMySqlTest,EvaluationExecutionMySqlMilvusTest,EvaluationReferenceMySqlTest`，15 项全部通过（7+7+1），含新增解释上下文评分回归；本轮确认 `EvaluationRunService` 评分上下文补充任务条件并支持 MERGED/EXACT_ALIAS/VECTOR 回退，解释样本从 N/A 修复为真实评判。
- 前端单元：`pnpm --dir frontend test`，7 套件 39 项通过。
- 前端构建：`pnpm --dir frontend build` 通过。
- 浏览器/组件回归（Vite + 路由 Mock，无需后端）：`playwright.chat-agent.config.cjs` 15 项（business-sql 3、chat-agent 2、workspace 10）全部通过；`playwright.evaluation.config.cjs` 5 项全部通过。
- Worker：`uv run --directory evaluation-worker --locked pytest -q`，33 项通过。
- 真实模型运行证据：完整证据 JSON 位于本轮 `.superpowers/g7/evidence.json`（被仓库忽略的证据目录），上述报告节选其报告字段；真实模型只用于第 7.1 节记录，其他回归使用确定性替身/Mock。
- OpenSpec：`openspec validate add-agent-evaluation-platform --strict` 通过；相关文件 `git diff --check` 与新增/修改文件尾部空白检查通过。

## 自查

按 `java-code-review` 由当前主智能体自查 Java、Mapper、迁移、任务状态、权限、隔离路径、报告口径与前端评测页面；本轮新增改动重点复核 `EvaluationRunService` 评分上下文构造：只发送任务条件与已核验业务上下文正文，仍执行 64 条/50000 字符上限，不泄露参考答案、SQL 凭据或 Worker 密钥，不改变评分适用性与失败语义。新增真实 MySQL 集成回归验证 EXPLAIN 路径使用 MERGED 上下文并可被真实评分请求携带（`EvaluationRunMySqlTest` 7 项通过）。

自查中由第 7.1 真实运行发现并修复：EXPLAIN/非 SqlAgent 路径缺少 FINAL_CONTEXT 导致 Faithfulness 误记 N/A；任务条件（区间/筛选）未进入评分上下文导致时间声明无法被核对。修复后解释样本获得真实评判分数。最终未发现未解决的阻断问题。

## 已知限制与剩余事项

- 本机 Ollama 缺少 `llama-server.exe`，真实 Embedding 模型未参与本轮运行，使用 64 维确定性测试向量；检索 RAG 指标不能代表真实中文语义检索效果。更换可用 Embedding 服务后应重跑第 7.1 真实模型样本。
- 真实生成模型在本轮 8 题完整问数中 3/4 执行成功、2/4 结果正确，分组样本因候选 SQL 被拒绝失败，订单数样本因截止时刻被模型解释为 `2026-12-11T16:00:00Z` 得到 8 而非 9；这些是真实模型结果，未修改标准或放宽校验；需通过提示/模型/样本调整后重跑，不能据此宣称真实模型通过率达标。
- Faithfulness 为辅助诊断；真实 Ragas 评判对中文/英文声明与上下文覆盖敏感，部分正确口径声明因上下文未包含规则快照原文被判不支持；需人工抽样校准，不将模型分数作为绝对真值。
- 结构检索标签未单独标注，报告结构来源显示 0 与无必需命中；原始 SCHEMA 排名和来源证据已记录。若需结构 RAG 成绩，应为样本补充结构知识/目录标注或单独评估来源。
- 真实模型证据保存在被忽略的 `.superpowers/g7/evidence.json`；未提交 Git，工作区既有未提交改动保持原样；本轮隔离 MySQL/Milvus 容器已停止，随机 schema/用户已清理，Milvus 中本轮生成的隔离测试集合保留在测试容器内。
