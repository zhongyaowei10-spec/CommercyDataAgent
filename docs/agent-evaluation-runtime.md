# 隔离评测运行与证据采集

当前运行入口采用 PostgreSQL + pgvector。商城、Agent 与 Java 评测编排位于同一 Spring Boot 应用，Python Ragas Worker 仅评分。主控制库保存任务、标准、冻结配置、证据和基线登记；每份基线使用同实例的独立 `commerce_eval_*` 数据库，不读取线上事实。

## 基线准备与封存

先按 [PG 部署说明](postgresql-deployment.md) 创建独立数据库、schema、角色，使用迁移账号执行当前 PG Flyway 和种子。再装载 [PG 新审核资产](../evaluation/postgresql-v1/README.md)。后台网页只选择服务端基线 ID，不接收 JDBC 地址、账号、DDL 或 Docker 命令。

```powershell
# 凭据由本机环境提供，不写入配置仓库
$env:COMMERCE_PG_URL='jdbc:postgresql://127.0.0.1:15439/commerce_eval_golden'
.\scripts\prepare-evaluation-baseline.ps1 -Database commerce_eval_golden -Container commerce-pg-eval-it
# 核对演练目标后，显式使用 -Apply；需要 COMMERCE_PG_MIGRATION_PASSWORD
```

准备脚本要求本项目容器标签、匹配的本机端口和 `commerce_eval_` 数据库名，拒绝重复装载及错误目标，不清库。整个装载事务创建 `evaluation_facts` 事实表、清单和 `evaluation_query.q_*` 视图，完成后撤销事实写权限；失败事务回滚。管理员变更账本需创建新基线，不能覆盖已登记来源。

| 身份 | 范围 |
|---|---|
| commerce_migrator | 显式初始化、事实封存及迁移，运行服务不使用 |
| commerce_app（基线元数据连接） | 读取冻结事实/规则/目录，写隔离会话、审计与索引状态，无事实写入/DDL |
| commerce_eval_query | 仅 SELECT 基线 evaluation_query 授权视图，用于 Agent 查询 |
| commerce_reference | 独立只读身份，仅 SELECT 同份基线视图，用于标准参考查询 |
| commerce_facts | 受控准备身份，基线装载完成后无事实写权限 |
| Worker | 无数据库凭据、连接和标准 SQL 执行能力 |

基线查询与参考账号必须不同，实际 `current_user`、有效授权及非特权身份均核验。三个连接的实际数据库和实例身份必须一致，并与主控制数据库隔离。通过 PG 依赖目录核对每个目录视图的实际来源，不能仅凭 `q_*` 名称或格式化定义认定安全；指向线上 commerce 或非允许来源时登记失败。

## 服务端配置

```yaml
commerce:
  evaluation:
    baselines:
      golden-core-pg-v1:
        database: commerce_eval_golden
        metadata-url: jdbc:postgresql://127.0.0.1:15439/commerce_eval_golden
        metadata-username: commerce_app
        metadata-password: ${COMMERCE_DB_PASSWORD}
        query-url: jdbc:postgresql://127.0.0.1:15439/commerce_eval_golden
        query-username: commerce_eval_query
        query-password: ${COMMERCE_EVAL_QUERY_PASSWORD}
        reference-url: jdbc:postgresql://127.0.0.1:15439/commerce_eval_golden
        reference-username: commerce_reference
        reference-password: ${COMMERCE_REFERENCE_PASSWORD}
        facts-schema: evaluation_facts
        query-schema: evaluation_query
        seed-version: golden-pg-v1
        schema-version: PG-S1
        manifest-hash: <该基线清单descriptor.sha256>
```

不配置 baselines 就没有可选运行基线。连接由独立 MyBatis 会话持有，不动态替换主 DataSource。元数据连接优先解析冻结事实，控制/知识对象仍来自各自 schema；查询和参考连接只解析授权视图。会话固定 UTC，经营时间为 Asia/Shanghai。连接池和查询有上限，构造失败关闭已打开的全部资源。

## 索引、登记与不可变身份

| API | 输入 | 作用 |
|---|---|---|
| POST /api/admin/evaluation/baselines/{id}/prepare-indexes | ruleVersion | 显式构建基线专用业务/结构空间 |
| POST /api/admin/evaluation/baselines/{id}/register | expectedHash | 首次封存登记；之后只核对，不覆盖 |

沿用管理员会话和 CSRF。候选版本需有规则/知识快照与兼容目录，构建不切换线上 active 指针。pgvector 空间包含基线 namespace、知识类型、版本、模型及端点摘要、维度、COSINE/EXACT 和配置摘要；线上、基线、业务/结构、测试模型之间隔离。运行不隐式创建索引，缺失明确拒绝。

清单的 sha256、POSTGRESQL 方言、seedVersion 必须与服务端配置匹配。事实指纹使用只读一致性快照，按授权表/列/行规范化，保留重复和 NULL、规范化 numeric/UTC 时间/JSON 键序，不包含随机数据库名。相同账本可在不同命名数据库重建相同语义指纹，连接来源身份另行封存。单表上限100000行、规范化行内容累计上限64MiB UTF-8，超限失败。执行前后检查事实和配置漂移，不能代替数据库封存授权。

## 冻结、执行与证据

`EvaluationExecutionService.prepare` 固定已发布评测集、基线/数据摘要、asOf、TopK、规则、知识/结构版本、生成模型、Embedding、提示版本及评分配置，并增加 PostgreSQL 引擎/版本、方言、database/factsSchema/querySchema、seedVersion、PG-SQL-1，以及业务和结构完整 VectorSpace/spaceId。Prompt 为 CHAT-SQL-PG-PROMPT-3。历史快照保持原值，不补写为 PG。

RETRIEVAL_ONLY 运行真实检索，不调用生成模型或经营查询；FULL_AGENT 使用现有 ChatAgent/SqlAgent Graph、两个 Tool、有限修复及只读执行。SQL_ONLY 保留审计、经营执行次数为0；仅结果模式隐藏 SQL/参数。只传问题、显式输出选项和固定时刻，reference、标准行、保留标签和 sourceCase 不进入模型。基线需存在发起管理员标识，不能冒用其他身份。

任务领取使用短事务，模型与检索在事务外；重复领取不重复执行，取消后的迟到结果不回写，中断后通过显式重试创建新尝试，历史尝试保留，重评分只使用原证据。没有新增并发或自动业务重试。运行配置和模式不可在过程中切换。

INITIAL/AFTER_TOOL/REPAIR/TOOL，业务/结构及 VECTOR/EXACT_ALIAS/MERGED/FINAL_CONTEXT/RULE_SNAPSHOT/CATALOG_PROJECTION 分别保存真实来源。原始命中保留排名、distance、score=1-distance、spaceId、版本及过滤原因；最终上下文排名单独记录。检索异常记 ERROR，不伪装空召回。BigDecimal 不通过 Double 中转。失败候选、未审核 Tool 请求和私有反馈不落证据；已授权检索 query 与结构结果可保留。

隔离 Agent 会话/审计通过 evaluation_execution_links 关联主控制任务，不进入线上历史及追问。参考 SQL 在独立 commerce_reference 的只读 MyBatis 事务中执行，使用冻结规则版本校验；失败记基线 ERROR，不混同 Agent 失败。PG 超时/锁状态按既有错误语义处理，Worker 协议不变。

## 公式、运维与验证

四项 RAG/经营对账公式见 [指标说明](agent-evaluation-metrics.md)，任务/评分见 [调度与 Worker](agent-evaluation-scoring.md)，距离及可比性见 [报告说明](agent-evaluation-reporting.md)。停止分派后可移除基线配置停用运行，保留控制记录、事实与空间，不删除历史或重新提交原中断尝试。恢复时核对原身份与指纹；变化需新基线/新标准审核。

在本次专用 PG 环境已准备角色、迁移及种子后，可执行：

```powershell
$env:JAVA_HOME="$HOME/.jdks/jdk-21.0.13.1+2"
$env:PATH="$env:JAVA_HOME/bin;$env:PATH"
$env:COMMERCE_PG_EVAL_IT='true'
.\backend\mvnw.cmd -f backend/pom.xml '-Dtest=Evaluation*PostgresTest,PgBaselineIsolationTest,PgEvaluationAssetTest,EvaluationDatasetTest,EvaluationModulesTest' test
python -m unittest discover -s scripts/evaluation -p 'test_*.py'
```

测试辅助仅连接专用127.0.0.1:15439环境，创建随机隔离数据库，资源清理由该测试容器生命周期负责。真实 PG/pgvector 验证存储、权限、状态机和固定结果，模型为显式确定性替身，不代表真实模型或 Ragas 质量。新评测库可使用 scripts/prepare-evaluation-database.ps1 显式创建，完整命令见PG部署说明。第5组证据见 [验收记录](superpowers/reports/2026-12-20-postgresql-group-5-acceptance.md)，默认部署/恢复及工程冒烟已在第6组完成，真实质量仍留第7组。
