# PostgreSQL 迁移第5组验收

日期：2026-12-20。变更 migrate-to-postgresql-pgvector，范围5.1–5.4，直接在 main 执行。复用增强版 tasks.md，当前主智能体顺序开发和 Java/L4 自查；未创建子智能体、worktree、额外提案或独立计划，未提交、推送或归档。第6、7组不勾选。

## 交付与验收结论

| 项目 | 实现及证据 |
|---|---|
| 5.1 冻结基线 | 独立PG数据库，元数据/Agent查询/参考查询三个身份；实际数据库、实例、角色权限与pg_depend视图来源核验。事实封存、相同账本跨随机库名指纹一致、JSON键序规范化、错源/漂移拒绝、线上写入不影响基线通过 |
| 5.2 新资产 | evaluation/postgresql-v1派生版本，100题、60/20/20、原知识组和预期行保持，8份基线、10个独立夹具模块；全部87次参考查询与原冻结结果核对通过。后台预检92题通过、8题明确拒绝，无删题/自动发布 |
| 5.3 任务与证据 | MyBatis PG JSON/冲突/更新/删除映射；冻结引擎、方言、database/schema、种子、完整业务/结构空间和算法。真实PG覆盖两种模式、SQL_ONLY零查询、仅结果隐藏SQL、初始/Tool证据、重复领取、取消迟到、中断、新尝试及重评分不再执行Agent |
| 5.4 报告 | 展示PG身份、spaceId、distance与1-distance；旧MySQL/Milvus或不兼容维度/度量/算法只并排展示。保留2/3、2/5、1/2及8/10、7/10公式、金额差、NULL、重复行和截断语义 |

固定核心账本仍为实付1095.00、退款279.00、支付订单9；另有318.00场景保持独立。原根目录 cases.json、manifest.json、reference-results.json 与 Git HEAD 内容一致，旧报告未重写。新资产标记 PG_MIGRATION_REVIEW/DRAFT_REQUIRES_REVIEW，需要人工完成复核后发布新版本。

## 实际验证

专用容器 commerce-pg-eval-it，标签 commerce.task=migrate-to-postgresql-pgvector-group-5，本机127.0.0.1:15439。实际 PostgreSQL18.7、pgvector0.8.7，镜像 pgvector/pgvector:0.8.7-pg18-trixie，digest sha256:ab49524d18df7200b74ac9a475e1db6297fc1eb57da4c214c63d10ecc4b754fa。角色从本项目受控引导脚本准备；测试创建的随机基线均位于本容器。

| 验证 | 实际结果 |
|---|---|
| 后端全量（JDK21，启用全部当前PG开关） | 370项：369通过、0失败/错误、1跳过 |
| Python评测资产/脚本 unittest | 15/15通过 |
| Python Ragas Worker pytest | 33/33通过；一条上游langchain-community弃用提示，未改依赖 |
| 前端单元测试 | 7套39/39通过 |
| 顾客端/管理端构建 | 两端成功 |
| 后台评测页Playwright | 5/5通过，实际Vue页面+API模拟，涵盖PG配置/报告展示、角色、迟到响应及重复点击 |
| PG资产对账 | PgEvaluationAssetTest执行全部87次参考查询；8基线及10模块账本/连续性回归通过 |
| 真实初始化CLI | dry-run/错误目标检查、首次Apply通过、重复Apply报已存在并回滚，原账本保持1095.00 |
| 真实参考CLI | 核心85题选择，65 REFERENCE_CHECKED、20 NOT_RUN、0 ERROR；gate_status=NOT_EVALUATED |
| 导入CLI | 生成输出与PG admin-import资产一致，100题及复核标记保留 |

唯一跳过为历史 ChatSqlMigrationUpgradeTest：测试旧MySQL V013升级路径，需旧COMMERCE_BUSINESS_IT环境；本次不启动旧MySQL，也未将它算作通过。当前PG迁移和会话/外键行为由新的PG迁移测试覆盖。本组其余当前PG测试实际执行，无将原MySQL评测测试直接删除来减少断言；已改为对应Postgres测试。

在已准备专用角色、数据库和种子的环境中，根目录命令：

```powershell
$env:JAVA_HOME="$HOME/.jdks/jdk-21.0.13.1+2"
$env:PATH="$env:JAVA_HOME/bin;$env:PATH"
$env:COMMERCE_POSTGRES_IT='true'
$env:COMMERCE_PG_BUSINESS_IT='true'
$env:COMMERCE_PG_AGENT_IT='true'
$env:COMMERCE_PG_VECTOR_IT='true'
$env:COMMERCE_PG_EVAL_IT='true'
.\backend\mvnw.cmd -f backend/pom.xml test
python -m unittest discover -s scripts/evaluation -p 'test_*.py'
# evaluation-worker目录：.\.venv\Scripts\python.exe -m pytest -q
# frontend目录：pnpm test；pnpm build；pnpm exec playwright test --config playwright.evaluation.config.cjs
```

执行日志位于本机 .superpowers/pg-group5-final.log、pg-group5-python-final.log、pg-group5-worker.log、pg-group5-frontend-test.log、pg-group5-frontend-build.log、pg-group5-browser.log、pg-group5-run-cli.log。它们是本次本机证据，不作为已提交产物。

## TDD、自查与已修复问题

核心只读视图/JSON规范化先写失败测试，再实现PG规则。真实集成暴露PGjsonb参数、返回类型INT8、SUM(boolean)、search_path及视图格式化问题，修复对应映射/方言转换/真实依赖核验，保留原预期值。全量回归发现4处旧单元测试仍断言MySQL反引号或占位符，更新为PG契约后全量通过。

本地参考脚本的G20含注入字面量，最初将字符串内分号误判为多语句；补失败回归后，改为理解双写引号的词法边界检查。拒绝字符串外多语句、注释及不支持的转义/美元引用；线上Java候选仍通过AST与实际数据库授权检查。修复后15项脚本测试、实际核心CLI及导入CLI通过，不重复无关Java全量。

按 java-code-review 技能由主智能体自查，重点核验：MyBatis分层/参数化JSON、BigDecimal/UTC与NULL、独立参考账号及冻结规则版本、事实不可写与视图来源、连接构造失败关闭、事务边界及取消迟到、指纹UTF-8字节上限、历史快照/成绩不改写、距离和可比性。L4专项检查覆盖错源/权限/基线漂移和任务恢复，无未解决的本组阻断问题。

## 限制与回退

8题 J11/T09/T10/A07/A08/A12/J09/T11保留并明确预检拒绝，涉及当前受限AST未支持的相关派生表、EXTRACT、窗口或区间语法。原生PG参考查询能执行，不代表可以放宽Agent允许语法；不得修改标准以追求全通过。92题的预检成功也不等于可自动发布，多轮/故障专项标记继续保留。

生成/Embedding使用显式确定性替身；Worker验证协议和实现，未调用付费真实评判模型。没有真实RAG质量分数、没有生产数据性能结论。默认部署冒烟和真实模型/Ragas质量留第6、7组。

事实装载仅向空白基线，失败事务回滚；已登记基线不可覆盖。需要变化时创建新基线/新标准审核，保留旧标准及报告。运行停用可停止分派、移除基线配置，恢复须核对原身份；不提供MySQL双写或自动反向迁移。

收尾只核验并移除本次标签容器commerce-pg-eval-it及其匿名卷，包含其中测试数据库；不使用宽泛down -v，不触碰现有DataAgent/langfuse及旧MySQL/Milvus容器/卷。资源清理结果在本报告末尾记录。

最终检查：OpenSpec strict通过、git diff --check通过（仅既有LF/CRLF提示），三份旧JSON与HEAD逐一哈希一致。清理前活跃commerce查询为0；已核对精确任务标签并stop/rm -v commerce-pg-eval-it，其他容器/卷未操作。tasks.md现为18/22，第6、7组4项未完成。
