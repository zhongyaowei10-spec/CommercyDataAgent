# 隔离评测运行与证据采集

第3组提供 EvaluationExecutionService 的同步执行能力，后续第5组的持久化调度复用该入口。当前没有额外 Java 服务，商城、Agent 和控制用例继续运行于同一 Spring Boot 应用。评测运行使用独立事实库和查询视图，控制库保存任务、冻结配置、证据及审计关联。

## 基线准备

由部署管理员准备可信的隔离 MySQL 事实库，包含已迁移的业务表、规则快照、知识快照、目录和 Agent 会话审计表。使用已有 evaluation/ 账本资产及 scripts/evaluation/generate.py 生成数据；物理模式升级到 V016。evaluation_dataset_manifest 的 singleton_id=1、descriptor 保存生成数据的清单，包含 sha256。生成 SQL 的内容应先在隔离环境审核，不能通过后台网页上传连接或执行建库语句。

参考 scripts/provision-query.sql，在同一 MySQL 实例创建单独的 *_query 库及只读 q_* 视图，视图必须指向该隔离事实库。将隔离库 schema_tables 的 physical_schema 绑定到实际查询库，保持规则和 schema_release_bindings 一致。查询账号只有 SELECT 权限，与元数据账号不同，不能使用 root 或业务写账号。元数据账号需要读取隔离事实、规则、知识、账户标识和视图定义，并写入隔离会话、审计与索引状态；事实表应保持不可变。

以下为服务端外部配置示意，凭据使用环境变量。这里的地址只是部署示意，后台不接收这些字段。

```yaml
commerce:
  evaluation:
    baselines:
      golden-core:
        metadata-url: jdbc:mysql://127.0.0.1:13329/commerce_eval_golden
        metadata-username: eval_metadata
        metadata-password: ${COMMERCE_EVAL_METADATA_PASSWORD}
        query-url: jdbc:mysql://127.0.0.1:13329/commerce_eval_golden_query
        query-username: eval_query
        query-password: ${COMMERCE_EVAL_QUERY_PASSWORD}
        manifest-hash: <生成清单中的64位sha256>
        schema-version: S1
```

普通部署不配置 baselines 即无可选运行环境，不会创建隔离连接。元数据和查询连接通过独立 MyBatis 会话持有，未替换或动态切换主应用 DataSource。生成的经营 SQL 继续复用现有只读客户端和权限检查，新增控制表、基线指纹和元数据操作通过 MyBatis。

## 索引和显式登记

管理员使用已有登录会话及 CSRF，通过以下入口准备服务端已配置的基线。

| API | JSON 输入 | 结果 |
|---|---|---|
| POST /api/admin/evaluation/baselines/{id}/prepare-indexes | ruleVersion | 生成该基线专用知识和结构集合，返回集合身份 |
| POST /api/admin/evaluation/baselines/{id}/register | expectedHash | 固定基线清单、事实指纹和连接身份摘要 |

候选规则必须已有版本化规则及知识快照，并绑定兼容 SQL 目录。准备候选索引不调用发布切换，也不更改线上 active 指针。候选 V2 与生效 V1 可以分别构建并检索。

Milvus 集合使用 eval_ 命名空间，按基线身份、数据源身份以及 Embedding 模型/维度分开，业务和结构集合继续分离。同名 V1 不会在不同基线或线上集合中相互覆盖。运行不隐式构建索引，缺失索引明确拒绝。

登记只允许使用服务端 manifest-hash 与实际 descriptor.sha256 一致的基线。首次显式登记将当前审核后的事实快照固定为 dataHash，不会声称已独立证明原始账本金额正确。标准金额的独立对账在第4组完成。重复登记只核对，不覆盖已有指纹；事实或连接变化需要新的基线 ID 及对应评测标准。

视图验证读取实际定义，确认授权 q_* 仅引用指定事实库的已允许经营表，不引用主库、账号密码或评测答案表。元数据和查询源的 MySQL 实例身份也会核对。视图不可核验或账号缺少核验权限时明确失败。

## 冻结与执行

EvaluationExecutionService.prepare 接收已发布评测集版本、基线 ID、清单摘要、asOf、TopK 和模式。返回 EvaluationRunContext，用于 evaluation_runs.config_json。冻结内容包括评测集摘要、规则、知识索引、结构目录、集合、Embedding 身份和维度、生成模型、提示协议版本、截止时刻、业务时区及 TopK。当前 Agent 业务时区为 Asia/Shanghai，不修改全局 Clock。

执行服务接收 runId、runSampleId、attemptId，验证三者归属及标准、时间、模式一致性。父任务须 RUNNING，EXECUTION 尝试须 PENDING。先在事务外进行事实预检，再用短事务领取尝试，检索和 Graph 调用始终在事务外。完成尝试可读回原结果，不重复模型调用。下一组调度实现会创建和推进这些任务状态，本组不增加临时任务启动接口。

- RETRIEVAL_ONLY 调用真实业务及结构检索，无生成模型调用、生成经营 SQL 或 Agent 会话。基线校验仍需读取事实指纹。
- FULL_AGENT 使用既有完整 Graph、意图模型、SqlAgent、校验器、有限工具/修复和只读执行器。按问题和 outputPreference 决定查询或 SQL_ONLY，不能从 expectedBehavior 推导模型路由。
- 样本 definition 可提供 outputPreference，必须显式包含合法的 returnSql、returnQueryResult 两个布尔值。缺省沿用原 Agent 行为。
- 仅传入问题、明确输出选项及固定时刻。reference、referenceAnswer、sourceCase、标准结果和保留标签不进入模型输入。
- 身份与资源归属继续校验。隔离库需有当前管理员对应的账户标识，缺失时拒绝执行，不冒充其他管理员。

Graph 使用真实耗时预算，日期解析使用冻结的 sqlAsOf。候选规则固定到本轮，执行中发布新的 active 指针不会替换所选规则。执行前后都会核对指纹和配置，事实发生变化时尝试标记 ERROR，不能把变化后的结果计为已完成样本。

事实指纹在只读一致性快照中按授权视图、列和行规范化。单表最多100000行，整体规范化内容最多64Mi字符，超限明确拒绝，未做大规模性能压测。隔离事实库应保持不可变，指纹前后检查不替代数据库的访问控制。

## 证据与会话隔离

业务知识和结构、INITIAL/AFTER_TOOL/REPAIR/TOOL、原始 VECTOR、EXACT_ALIAS、MERGED、FINAL_CONTEXT、RULE_SNAPSHOT、CATALOG_PROJECTION 分别保存。仅真实发生的来源记录证据。

原始命中保留 rank、ID、版本和分数，标注 WRONG_VERSION、UNAUTHORIZED_OR_DISABLED、DUPLICATE、BEYOND_K 或 ACCEPTED。过滤失败不保存不可信正文，接受条目的正文重新取自同版授权快照。TopK 真实传给向量搜索，普通调用继续使用原默认值，工具仍受已有申请及范围上限约束。

最终上下文按模型实际使用的知识顺序记录，并保存已授权的规则及有界目录投影。检索依赖失败记录 ERROR 和受控错误码，不冒充空召回。原始排名和最终上下文排名不能混用，评分阶段据所选来源计算。共享 Graph、历史投影和已完成评测尝试读回保留 BigDecimal，不通过 Double 中转大额小数。评测与正式问数使用相同数值处理，接口继续返回 JSON 数字。

每次执行的记录落在 evaluation_retrieval_records。失败候选、原始工具请求对象、私有 requestId、绑定值及内部修复反馈不写入这些记录。允许保留实际检索 query 和审核后结构结果，用于复现检索过程。

Agent 会话和 SQL 审计保存在隔离库，evaluation_execution_links 保存基线、agent_run_id、conversation_id、turn_id。主库普通会话列表、追问上下文和用户历史不包含这些轮次。内部图状态里的 evaluationContext 不进入 Agent 历史白名单。仅结果模式仍隐藏 SQL 和参数，SQL_ONLY 有审计但经营执行次数为0。

## 指标、参考查询与对账

四项 RAG 指标、参考查询受控执行、经营结果比较和经营指标分母规则见 [评测指标、参考查询与经营对账](agent-evaluation-metrics.md)。参考查询只通过服务端配置基线的只读 MyBatis 事务执行，不接收网页 JDBC 地址或 Docker 命令；参考失败标记基线 ERROR，不混同 Agent 执行失败。评测 Worker 仅接收评分协议字段，不持有数据库连接或凭据。

## 任务调度、Worker 评分与运维

持久化任务 API、状态流转、取消/中断/显式重试/重评分语义、Worker 评分协议与配置、真实评判模型抽检局限及 Compose 可选 Worker 启停/停用/回退见 [评测任务编排、Worker 评分与运行配置](agent-evaluation-scoring.md)。第 5 组起 `EvaluationRunService` 复用本组的隔离执行入口，后台线程以任务发起管理员身份调用真实链路，不改变 HTTP 会话隔离。

## 报告与后台页面

逐题报告、批次对比 API、可比性判定规则及后台「评测中心」四个入口的使用说明见 [评测报告 API 与后台使用说明](agent-evaluation-reporting.md)。

## 恢复与验证

控制库升级 V016 新增基线登记和跨库关联两表，V015 的8张评测表继续保留。回退应用前停止分派任务，保留控制表、基线和历史记录，不清理业务数据；移除基线配置可停用对应运行能力。自动恢复、取消与显式重试由第5组统一实现，不能把中断中的同一尝试重新提交模型。

真实 MySQL/Milvus 集成测试使用独立随机控制库、事实库、查询视图、只读用户和基线专用集合，完成后仅清理自身资源。模型与 Embedding 使用明确的测试 profile，验证工程链路及隔离边界，不能据此宣称真实模型 RAG 质量或经营准确率。

```powershell
$env:JAVA_HOME="$HOME/.jdks/jdk-21.0.13.1+2"
$env:Path="$env:JAVA_HOME/bin;$env:Path"
$env:COMMERCE_BUSINESS_IT="true"
$env:COMMERCE_BUSINESS_MYSQL_PORT="13329"
$env:COMMERCE_TEST_MILVUS_PORT="19559"
.\backend\mvnw.cmd -f backend/pom.xml "-Dtest=EvaluationExecutionMySqlMilvusTest" test
```
