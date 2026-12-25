# PostgreSQL 迁移第 4 组验收

2026-12-20，main 分支，仅执行 migrate-to-postgresql-pgvector 的 4.1–4.4。遵守根 AGENTS.md，由当前主智能体顺序开发、测试及 Java/L4 自查，未创建子智能体、worktree 或独立计划，未提交和推送。保留第 1–3 组及此前的未提交改动。

## 实现

- 用 PgVectorMapper/Provider 和 PgVectorTypeHandler 替换 Milvus。SQL 均通过 MyBatis；维度表名只来自受控整数，向量和值使用绑定。首版精确余弦，无 HNSW/IVFFlat，distance 原值与 score=1-distance 同时保留，并按 entryId 的 C 排序稳定打破并列。
- VectorSpace 固定 backend、模型/端点摘要、维度、COSINE/EXACT、配置摘要、namespace 和 BUSINESS/SCHEMA 类型，身份不含凭据。V007 建立空间及 64/1536 维表，V008 禁止运行角色更新/删除空间身份，V009 将完整空间纳入业务/结构索引登记主键。旧 V001–V006 不改写，旧集合列前向改名，旧索引需要重建。
- 业务、结构、线上及评测工厂共享同一适配器，但按不可变空间、namespace、发布版本及知识类型过滤。模型/端点或维度变化拒绝使用旧候选；SQL 任务冻结 businessSpaceId/schemaSpaceId，初始、Tool、修复核对身份。评测上下文使用 knowledgeSpaceId/schemaSpaceId，原始命中保留距离和空间，但评测 SQL/基线迁移仍属第 5 组。
- 候选持久化内容摘要；Embedding 每批 20 条、在事务外调用，稳定主键 upsert 支持中断恢复。完成及激活前逐条核对计数/摘要。保留原领取令牌和租约，旧令牌不能提交完成；重试不换版本或条目 ID。
- 激活短事务复核生效指针、候选状态/空间/摘要、向量完整性及目录身份，无远程模型调用；并发发布不能覆盖已变化的指针。失败保留旧版，新轮次使用新版本，在途轮次使用旧版本，旧空间不自动删除。
- 移除 spring-ai-milvus-store、SDK、客户端 Bean、HTTP 探测及 shaded gRPC。SqlDeadline 使用线程内单调时钟，保留嵌套预算与取消计时器；结构召回保留六秒范围，向量搜索/完整性查询另有六秒 Mapper 超时。
- /api/health 分开返回 postgresql、pgvector、knowledge、embedding、worker。未发布、未索引、维度未准备、模型未配置与数据库失败分开；Worker 默认 DISABLED，CONFIGURED 仅表示启用，非远程评分健康保证。后台显示空间、维度、状态及检索距离/分数。

## TDD 与回归证据

核心发布安全测试先 RED：缺向量及错误摘要均复现“未抛错且仍激活”，随后添加完整性及切换事务复核并转 GREEN。存储测试先验证缺少 vector_spaces 的真实 PG 失败，再应用新增迁移并通过。早期测试配置/编译错误不当作有效 RED。普通配置和机械协议字段迁移采用直接修改、自检。

| 测试类 | 通过数 | 主要证据 |
|---|---:|---|
| PgVectorStorageTest | 2 | 真实 vector 绑定、重复写入、同分稳定排序、K/实际数量、版本/模型/namespace/类型隔离、NaN/Infinity/零向量/维度拒绝 |
| PgVectorLifecycleTest | 4 | 41 条构建第二批崩溃后仅20条，恢复及重复构建后仍41条；Embedding 无事务；适配器重开、评测工厂隔离、缺维度无 DDL、错误不当空结果、身份表不可变 |
| SqlPgVectorIndexTest | 1 | 结构索引持久化、重开、与业务空间分离及真实召回 |
| AgentPostgresVectorTest | 5 | 真实 Graph/SQL/向量、318/258元、销量2件、多轮、历史、重试、归属、候选隔离与重开 |
| ReleaseActivationPostgresTest | 4 | 整体激活、停用条目不被向量召回、不可见候选失败、同版重试、发布中的旧轮次继续使用旧版 |
| PgPublicationSafetyTest | 5 | 缺向量、错误摘要、模型变化拒绝；重复领取/过期恢复/旧令牌失败；验证后指针变化时取消激活 |
| DependencyHealthServiceTest | 5 | PG/扩展故障、未发布知识、模型缺失/维度缺失、已发布候选及可选 Worker 状态 |
| SqlDeadlineTest | 2 | 嵌套预算、过期及恢复线程上下文 |

上述数量是类级覆盖说明，不额外加到全量统计。模型/Embedding 为显式确定性替身，数据库、pgvector、MyBatis、事务、Graph、发布和权限为真实实现。

几何验证使用同向/反向向量，距离分别为 0/2、分数为 1/−1；没有用归一化或阈值伪造预期。真实经营样本仍为实付 318.00、家居 258.00、家居销量 2；“本周”用 evaluation 隔离配置固定 2026-12-12 时钟，未因当前日期改变参考值。

### 最终执行结果

使用 JDK 21.0.13.1+2、PostgreSQL 18.7、pgvector 0.8.7，镜像 digest 沿用第 1 组。启用四个 PG 开关，并限制测试上下文连接池，避免多个 Spring 上下文累计耗尽 PG 的100连接额度：

```powershell
$env:JAVA_HOME="$HOME/.jdks/jdk-21.0.13.1+2"
$env:PATH="$env:JAVA_HOME/bin;$env:PATH"
$env:COMMERCE_PG_VECTOR_IT='true'
$env:COMMERCE_PG_AGENT_IT='true'
$env:COMMERCE_PG_BUSINESS_IT='true'
$env:COMMERCE_POSTGRES_IT='true'
$env:SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE='2'
$env:SPRING_DATASOURCE_HIKARI_MINIMUM_IDLE='0'
.\backend\mvnw.cmd -f backend/pom.xml test
```

- 后端全量 **361 项：337通过、24跳过、0失败、0错误**，日志 .superpowers/pg-group4-accepted.log。曾运行 clean test 清除已重命名旧类的产物，再完成本次通过；未用删除断言或关闭旧测试绕过失败。
- 全量后的主智能体自查移除候选列表未使用的逐行空间详情查询，避免引入 N+1，并新增向量 Mapper 访问边界测试。仅复验受影响的 PackageBoundariesTest、PgPublicationSafetyTest、ReleaseActivationPostgresTest，**21/21通过**（架构12、发布安全5、发布流程4），日志 pg-group4-review-green.log；不重复跑未变化的其他范围。随后 -DskipTests package 成功。
- 24项跳过为尚待第5组转换的评测集成及保留的历史 MySQL 升级测试，未将跳过计为通过。原 Agent/结构索引/发布集成类已转 PG 并保留断言，不再依赖 Milvus。
- 前端 `pnpm test` **7套39项全部通过**，`pnpm build` 两端成功。真实打包应用在18248端口运行，Playwright `playwright.knowledge-pg.config.cjs` **2/2通过**：管理员维护/字段口径/规则试算/构建持久化、PG状态与空间展示，运营入口仍隐藏。
- 实际健康响应为 postgresql=UP、pgvector=READY、knowledge=READY、embedding=READY、worker=DISABLED。启动应用未提供 Milvus 地址，打包产物无 Milvus 依赖。
- OpenSpec strict、diff 与新增文件空白检查通过。库迁移001–009成功，未建立近似索引。额外1024维初始化及重复执行成功，列类型 knowledge.vector(1024)、owner为commerce_migrator，应用无schema CREATE但有必要DML。

额外维度 CLI 已验证演练、错误数据库拒绝，以及真实 `-Container commerce-pg-vector-it -Apply`，凭据仅经环境变量传递。SQL入口重复执行不修改原表或删除数据。本机未安装 psql，实际使用受标签/端口校验的容器内客户端；未把未运行的本机 psql 路径声称为已测。

## 主智能体 Java 自查与 L4 风险

按 java-code-review 由当前主智能体自查，没有分派 Review。核对授权入口→冻结修订/规则/条目→租约/批次→完整性→代表试问→锁生效指针→审计/在途引用，及向量召回→初始/Tool证据→独立只读执行路径。检查安全、数据库、事务、并发、正确性、资源、架构和测试参考。

自查/回归发现并修复：空间遗漏于索引登记主键导致同模型/维度不同配置冲突；完整性不足允许缺向量/摘要错误激活；列表详情查询增加无用的逐行I/O。补充完整空间键、短事务复核、明确状态与边界测试，最后均已复验。存储参数不拼接，运行账号无DDL/空间身份更新权限，模型调用不置于发布事务，错误不回退其他空间。

嵌套截止时间与只读查询预算保持，未新增异步、缓存、自动业务重试或分析规划。租约过期允许幂等重做，但完成状态必须匹配当前令牌。旧模型空间须保留匹配配置方可使用，不声称新模型能自动读取旧向量。未发现本组范围内未解决的阻断问题。

## 环境、清理与剩余范围

本次专用容器 commerce-pg-vector-it，标签 commerce.task=migrate-to-postgresql-pgvector-group-4，绑定127.0.0.1:15439。初始库 commerce_agent_test，另准备 commerce_business_test/commerce_foundation_test 供前三组联合回归；管理员vector_bootstrap，角色、schema和临时密码按前组验收的同一引导脚本准备，初始化使用独立commerce_migrator。集群角色只创建一次，追加数据库复用去除CREATE ROLE语句的同一schema/权限脚本。

重建可沿用第3组容器步骤，更换本组容器名、标签及管理员，再运行初始化脚本到当前001–009。先停止测试应用的本次PID，核对容器精确标签后只停止/删除本次容器及其匿名卷；不清理其他DataAgent容器或旧MySQL/Milvus卷。

本组只完成4.1–4.4。第5组继续PG评测Mapper、冻结基线、参考SQL、任务与报告可比性；第6、7组完成完整默认部署、全链路冒烟和真实Embedding/生成/Ragas质量。Python Worker未变更、未重跑测试，不使用确定性向量成绩代替真实RAG质量，不提前归档变更。
