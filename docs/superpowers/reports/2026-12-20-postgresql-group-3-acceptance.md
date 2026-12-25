# PostgreSQL 迁移第 3 组验收

2026-12-20，main 分支，范围为 migrate-to-postgresql-pgvector 的 3.1–3.4。遵守根 AGENTS.md，由主智能体在当前仓库顺序执行、验证与 Java/L4 自查，未创建子智能体、worktree、独立 Plan，未提交或推送。第 1、2 组及此前工作保留。

## 实现与 TDD

- V006 前向迁移创建 PG-S1/PG-SQL-1 授权目录，保留 S1。database/schema/dialect 明确分离，pg_catalog 收集真实字段类型，模型 Prompt、任务、裁剪目录、Graph 恢复及审计身份一致；Prompt 标识 CHAT-SQL-PG-PROMPT-3。
- SqlPolicy、PublishedMetricPolicy、SqlFilterPolicy 使用 PG 标识符规则和必要 CAST/时区 AST，保持发布口径与字段来源证明。拒绝 MySQL 方言、任意函数、系统对象、写 CTE、多语句及锁。numeric precision/scale 显式限界。
- ReadOnlyQueryClient 改用独立只读 MyBatis Mapper/Provider，不借写数据源。请求级会话核验身份和有效权限，事务局部设置时区、search_path、执行/锁超时，截止取消并关闭连接。保留并发、行列/字节上限和结果顺序。
- PG SQLSTATE 转稳定错误分类；执行失败终止，不回模型绕过权限或口径。执行前可修复的 BIND_TYPE 等错误仍受 3 次模型、2 次 Tool、1 次修复上限约束。
- 修复真实集成测试发现的两处目录身份丢失，以及 PG 驱动连接时区覆盖角色默认值的问题。Hikari 初始化明确 UTC，未改动原 318/258 预期金额。

核心 PG 方言测试先 RED，再实现；timestamp 错类型的 Graph 回归先证明原实现误入执行，随后改为执行前修复。自查另以 RED 复现带 schema 的物理对象误解析为同名 CTE，修复为仅无 schema 名称可解析 CTE，保留合法 CTE 正例。日志保存在本机 .superpowers/pg-group3-*.log，不作为版本化交付依赖。

## 验证证据

真实数据库为 PostgreSQL 18.7、pgvector 0.8.7，镜像 digest 与第 1 组固定值一致。JDK 21.0.13.1+2，未变更 Graph、MyBatis、模型依赖版本。

| 验证类 | 通过数 | 覆盖 |
|---|---:|---|
| PostgresDialectPolicyTest | 5 | PG 日期/时区参数、标识符、numeric 精度、MySQL/恶意语法拒绝、口径证明、CTE/物理对象分离 |
| SqlCatalogTest | 6 | database/schema/契约、目录投影、UTC、字段类型漂移、无绑定、越权与中文注释 |
| ReadOnlyQueryClientTest | 9 | 真实授权、列级误授权拒绝、注入值绑定、大额小数/NULL/UTC、1000 行/1 MiB、超时/锁等待及后续连接可用 |
| SqlAgentGraphTest | 9 | 真实 Graph 与 PG 查询、预算、错误字段、归属、多轮、重试、历史版本 |
| ChatSqlAgentIntegrationTest | 16 | 两个 Tool→修复→执行、比较候选、SQL_ONLY、仅结果、多轮、审计、参数修复及三类执行错误直接终止 |

Graph 的模型和向量边界显式使用替身，数据库、MyBatis、只读权限、Graph 编排、事务及审计为真实实现。SQL_ONLY 验证经营执行 0 次，普通查询 1 次，同期查询 2 次；最长路径模型 3 次、Tool 2 次、修复 1 次，保存一次。仅结果的响应和历史不泄露 SQL。失败候选不进入已接受快照。

真实样本按固定时间核对实付 318 元、家居追问 258 元、清空筛选回到 318 元；看板与问数同口径对账。日分组、无数据、原规则历史快照及新规则重新解析均保留原断言。该样本与第 2 组总账本 1095.00/279.00/9 分别验证，没有混用参考值。

### 命令及结果

仓库根目录执行，预先按下节准备三个隔离数据库：

```powershell
$env:JAVA_HOME="$HOME/.jdks/jdk-21.0.13.1+2"
$env:PATH="$env:JAVA_HOME/bin;$env:PATH"
$env:COMMERCE_PG_AGENT_IT='true'
$env:COMMERCE_PG_BUSINESS_IT='true'
$env:COMMERCE_POSTGRES_IT='true'
.\backend\mvnw.cmd -f backend/pom.xml test
```

- 后端全量 349 项：315 通过、34 环境跳过、0 失败、0 错误。包含第 1、2 组真实 PG 回归。日志 pg-group3-final.log。
- 全量后的自查新增 CTE 回归及最小修复，按仓库规则只复验受影响范围：PostgresDialectPolicyTest、SqlPolicyTest、PublishedMetricPolicyTest、SqlValidationServiceTest、ChatSqlAgentIntegrationTest、SqlAgentGraphTest，47 项全部通过、0 跳过。筛选约束由既有校验与 Graph 用例覆盖。日志 pg-group3-review-green.log。
- 跳过项为尚待第 4、5 组迁移的 Milvus/评测集成及保留的历史 MySQL 升级测试；未删除测试降低覆盖，也未将跳过计入通过。真实模型、真实 pgvector 检索、评测质量和 UI 冒烟未在本组验收。
- OpenSpec strict、git diff --check 通过；V001–V005 未重写，Agent 测试库 Flyway 001–006 全部成功。检查活动 commerce-agent-query 查询和 CHATSQL 测试订单残留均为 0。

## 主智能体 Java/L4 自查

使用 java-code-review，由主智能体自查本组 DTO/协议、Graph 恢复、目录 Mapper/Service、AST/指标规则、执行 Service、只读 Mapper/Provider/Client、配置及测试。核对入口权限→固定发布/目录→初始/Tool/修复→校验→只读执行→审计保存路径，检查安全、正确性、数据库、资源生命周期、架构和状态恢复。

重点确认只读 Mapper 不被应用写数据源扫描，架构测试约束仅独立适配器访问；Provider 绑定值而非拼接值；校验 effective column privileges、角色继承、CREATE/TEMP 和自定义函数；SELECT/元数据查询统一走 MyBatis。原始驱动错误不进入模型反馈，执行错误不消耗新一轮生成去绕过安全边界。

发现并修复 CTE/schema 名称解析缺陷，回归先失败后通过。检查比较查询共享预算、取消后的连接关闭及许可释放、NULL 行映射、大额小数、冻结身份和同轮只保存一次。未发现本轮范围内未解决的阻断问题。

## 测试环境与清理

本次仅创建容器 commerce-pg-agent-it，标签 commerce.task=migrate-to-postgresql-pgvector-group-3，绑定 127.0.0.1:15439。镜像为部署文档固定 digest。通过挂载 scripts/postgresql/001-bootstrap.sql 初始化 commerce_agent_test，临时管理员 agent_bootstrap，使用测试固定角色密码（bootstrap-test/migration-test/app-test/query-test/reference-test/facts-test/eval-query-test）。再执行 initialize-postgres.ps1，COMMERCE_PG_URL 指向该库。

联合回归还在同一容器创建 commerce_business_test 和 commerce_foundation_test。角色属于集群，只创建一次；对追加数据库执行去除 CREATE ROLE 语句的同一引导脚本，保留 schema/授权/扩展准备，再分别初始化。Foundation 的迁移回归按其测试入口自行运行。可参考前两组验收报告的容器及初始化步骤，将容器名、管理员、数据库和标签替换为本组值；所有凭据仅供专用测试环境。

结束前核对容器标签，仅停止并删除本次 commerce-pg-agent-it 及其匿名卷，不处理其他容器或旧 MySQL/Milvus 数据卷。

## 后续边界与兼容

只交付第 3 组。第 4 组仍需替换 Milvus 适配器、健康检查和发布流程，并移除 SqlDeadline 对 Milvus shaded gRPC Context 的编译引用；第 5 组适配评测 SQL、执行上下文和身份比较。第 6、7 组再完成默认部署、UI、真实模型及质量验收。

这是用户授权清空后重建的迁移，不提供旧 MySQL 在线兼容或双写。V006 为前向迁移，失败由数据库事务回滚；旧环境/卷保持，回退必须恢复完整匹配的应用与数据库版本，不将旧二进制接到已迁移库。SQL 通道默认关闭，初始化及授权由独立身份完成。前端和 Python Worker 本组未变更，未重复测试。
