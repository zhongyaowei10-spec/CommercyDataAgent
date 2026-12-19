# Agent 评测平台第4组验收

2026-12-18，agents-eval 分支，范围为 add-agent-evaluation-platform 的 4.1、4.2、4.3。按 tasks.md 在原工作区顺序执行开发、验证和自查，未创建独立计划或子智能体。

## 交付

- `EvaluationRagMetrics`：实现 Recall@K、Precision@K、MRR@K、必需知识齐全率及适用性判定。等价组按组命中，重复 ID 保留首次出现，去重后截取前 K；未标注与审核空标准为 N/A 且空标准单列无关召回；检索 ERROR 不冒充零返回；宏平均仅计适用样本并统计适用/不适用/错误数量及齐全率分子分母。
- `EvaluationReferenceService` 与专用 `EvaluationReferenceMapper`/`EvaluationReferenceSql`：通过服务端已配置隔离基线的只读 MyBatis 事务执行审核参考 SQL，执行前后核验冻结基线与指纹，并核对执行结果与审核标准一致。仅接受单条已验证只读 SELECT、绑定参数、5 秒超时及 5000 行上限；写操作、多语句、越权对象、未绑定/多余参数在触达数据库前拒绝。参考失败统一返回 `status=ERROR`、`failureSource=BASELINE` 与受控错误码，不泄露 SQL、绑定值或凭据；不接收网页 JDBC 地址或用 Docker 作为数据库接口，Worker 无数据库连接与凭据。
- `EvaluationResultComparison`：按类型族与单位语义对齐列，使用 BigDecimal 审核精度/舍入比较金额，区分 NULL、零、空字符串与空结果集，无序结果保留重复次数，有序结果按参考 SQL 的 ORDER BY 校验顺序与并列键，截断一律失败；比较 WHERE/HAVING 条件并结合绑定参数报告缺失或多余条件，结果相同但条件错误时数值匹配而端到端失败。
- `EvaluationBusinessMetrics`：以固定应查询样本为分母计算执行成功率、结果正确率和端到端通过率；错误澄清保留分母；SQL_ONLY 不进入查询类分母，按零执行与校验通过判行为；参考基线错误计入基线 ERROR 且不误判 Agent 执行失败，取消、中断、基线错误或评分错误使整批为 INCOMPLETE。
- 公式、字段、参考查询边界和比较规则见 `docs/agent-evaluation-metrics.md`，并从 `docs/agent-evaluation-runtime.md` 链接；Worker README 补充无数据库凭据说明。
- 新增固定核心账本测试夹具 `backend/src/test/resources/evaluation/golden-v1-ledger.sql`，由 `scripts/evaluation/generate.py --dataset golden-v1 --module core` 生成，仅用于隔离测试 schema。

## 验证结果

使用 JDK 21.0.13.1。

- 定向单元测试：`.\backend\mvnw.cmd -f backend/pom.xml "-Dtest=EvaluationRagMetricsTest,EvaluationResultComparisonTest,EvaluationBusinessMetricsTest,EvaluationReferenceSqlTest,EvaluationReferenceServiceTest" test`，42 项通过：RAG 指标 11、结果比较 11、经营汇总 8、参考 SQL 绑定 4、参考服务 8。覆盖 A/B/C 与 X/A/B/Y/Z 的 2/3、2/5、1/2 和不完整，等价组、重复 ID、零返回、未标注、审核空标准、宏平均分母；金额精度/舍入、单位与语义列、NULL/零/空集合、多重行、排序/并列、截断、错条件同金额、错误澄清、SQL_ONLY、基线错误与不误诊；参考查询写操作、多语句、越权对象、未绑定参数、超时、行数/列/快照不一致和基线不匹配拦截；仓库资产 J01 固定标准 1095.00 元回归。
- 真实 MySQL 集成：开启 `COMMERCE_BUSINESS_IT=true`、`COMMERCE_BUSINESS_MYSQL_PORT=13329` 运行 `-Dtest=EvaluationReferenceMySqlTest`，1 项通过。测试创建并删除随机 schema，装载固定核心账本后通过只读 MyBatis 参考查询得到实付 1095.00 元、成功退款 279.00 元，有序查询保持顺序；同版 V1 `AnalyticsService` 共享指标得到 1095.00 与 279.00，用 `EvaluationResultComparison` 交叉核对一致。
- Worker：`uv run --directory evaluation-worker --locked pytest -q`，26 项通过，包含新增的依赖、源码与协议无数据库连接字段/凭据测试 3 项。
- 后端全量：最终根目录执行 `.\backend\mvnw.cmd -f backend/pom.xml test`，285 项中 212 项通过、73 项按环境开关跳过，无失败或错误，包含架构边界测试；定向批次与全量存在重叠，不累计。
- `openspec validate add-agent-evaluation-platform --strict` 通过；新增文件尾部空白检查通过。

## 自查

按 java-code-review 由当前主智能体自查，范围为本次新增指标、比较、经营汇总、参考查询执行、MyBatis 边界及测试，核对权限与数据源、超时/行数上限、金额与时间精度、SQL 只读边界、事务与错误分类。补充了 EXISTS/IN 子查询条件归一化、检索 ERROR 不依赖 K 的处理，并增加真实 MySQL 有序查询回归。未发现未解决的阻断问题。

## 限制与剩余事项

- 参考查询经隔离事实库的只读 MyBatis 事务执行，依赖只读事务设置、SELECT-only 策略校验和专用 Mapper 不提供写方法；部署时仍应按最小权限准备隔离库元数据账号。Agent 专用只读视图账号继续用于业务查询，未改变线上查询数据源。
- 超时通过受控异常映射测试，未使用休眠或构造真实慢查询；行数上限由 SQL 外层上限与结果检查保证。条件比较采用表别名去除、谓词顺序无关和绑定值归一后的谓词多重集，语义等价但结构改写较大的 SQL 可能被报为条件差异。
- Worker 无数据库凭据通过静态依赖、源码与评分协议字段测试验证，尚未替代部署侧凭据扫描。
- 第5组任务调度、Ragas Worker、第6组报告 API 与页面及第7组真实模型全链路验收尚未实施。
- 保持工作区既有未提交改动，本轮未提交 Git；本轮启动的隔离 MySQL 容器已恢复停止，未触碰其他服务与日常数据。
