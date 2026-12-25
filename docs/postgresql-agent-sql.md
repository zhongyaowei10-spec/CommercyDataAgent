# PostgreSQL Agent 查询协议与执行边界

迁移第 3 组完成 PG 授权目录、候选校验及受限执行。ChatAgent 仍是唯一入口，SqlAgent 只生成候选；没有扩大 Loop、Tool 或经营分析范围。第 4 组已完成[实际向量存储与知识发布](postgresql-vector-publication.md)，第5组已完成 [PG评测运行适配](agent-evaluation-runtime.md)。

## 身份与时间

- V006 前向迁移新增目录 `PG-S1`、查询契约 `PG-SQL-1`、物理迁移身份 `PG-006`，将初始发布 V1 绑定至新目录；原 S1 保留。
- database 是真实数据库名，schema 是授权视图空间 analytics_query，dialect 固定 POSTGRESQL。它们贯穿类型化任务、裁剪目录、Graph 参数恢复、ValidatedSql 及审计；模型和知识正文不能覆盖。
- pg_catalog 的 format_type 保留 numeric 精度及时间类型。绑定数据库不一致、版本缺失或物理字段/类型漂移均拒绝继续。
- 类型化任务协议仍为 1、模型结果协议仍为 2；审计 Prompt 为 `CHAT-SQL-PG-PROMPT-3`。评测运行快照现已冻结该协议及完整PG/空间身份。
- 日期范围和 asOf 由 Java 固定，筛选为 Instant 的左闭右开区间。应用 Hikari 与只读查询会话均固定 UTC；业务日期显式使用 Asia/Shanghai，不依赖驱动或 JVM 默认时区。

## AST 与参数

JSqlParser AST 检查来源、字段、关联、参数和已发布指标证明；Provider 占位符转换不承担语义授权。仅允许受限 SELECT、CTE、派生查询、关联和聚合。未引用名称折叠小写，双引号仅接受规范小写名称；带 schema 名称仅解析物理对象，不能借同名 CTE 通过授权。

金额仍为 BigDecimal/numeric，CAST 类型受白名单限制，numeric 精度 1–38、scale 不大于 precision。拒绝反引号、MySQL 专属函数、regclass 等对象类型、未知 AST、写 CTE、多语句、锁、系统对象和任意函数。

日分组使用 `CAST(e.occurred_at AT TIME ZONE ? AS DATE)`，也支持受限 date_trunc/to_char。口径证明检查真实事件字段与 Asia/Shanghai 参数。典型绑定顺序是时区 STRING、事件类型 STRING、起止 INSTANT、其他筛选。值不拼入 SQL；错误 LONG/INSTANT 参数类型在执行前生成 BIND_TYPE 修复反馈。

SQL_ONLY 仍执行目录、AST、筛选及指标证明，经营 SQL 执行次数为 0。仅结果模式在当前响应、历史和重试投影中隐藏 SQL/参数。

## 独立只读 MyBatis 通道

ReadOnlyQueryClient 每次请求创建并关闭独立物理连接和 MyBatis 会话，只注册 mapper.query.ReadOnlyQueryMapper，不借用应用写数据源。Service 不直接执行 JDBC SQL；连接设置、取消和结果元数据访问留在适配器。

执行前核验 current_database/current_user、角色能力、成员关系和有效授权。拒绝基础表/跨 schema 读取、列级越权、写入/转授权、序列访问、schema CREATE、数据库 CREATE/TEMP 及可执行的非系统函数。PG 普通系统元数据按数据库机制可见，模型 SQL 另受 AST 白名单限制；权限失败不降级使用写身份。

Provider 只接受受控单条 SELECT，检查模板和占位符数量，转换为 MyBatis 绑定参数，外层最多读取 1001 行以判断截断。结果保持列顺序、NULL、大额 BigDecimal 和 UTC 时间。

| 限制 | 当前行为 |
|---|---|
| 并发 | 最多 4，繁忙即拒绝 |
| 单次截止 | 最多 5 秒，并受本轮剩余预算约束；同期候选共享预算 |
| 驱动超时 | connectTimeout 按秒计算为 1–3 秒，socketTimeout 6 秒作为后备 |
| PG 超时 | 事务局部 statement_timeout、lock_timeout，取剩余毫秒 |
| 取消 | 到期 abort 当前连接，关闭会话并释放许可，无自动执行重试 |
| 结果 | 最多 1000 行、150 列、1 MiB UTF-8；行/字节超限标记截断，列超限拒绝 |

## 错误与有限修复

| SQLSTATE | 对外分类 |
|---|---|
| 57014 / 55P03 | QUERY_TIMEOUT |
| 42501 / 25006 | QUERY_PERMISSION_DENIED |
| 42703 / 42P01 / 3F000 / 3D000 | QUERY_CATALOG_MISMATCH |
| 22xxx | QUERY_PARAMETER_ERROR |
| 其他 | QUERY_UNAVAILABLE |

这些执行错误全部终止当前轮次，由用户显式重试，不回到模型生成。反馈不携带数据库原始消息、失败 SQL 或原始 Tool 参数。修复仅发生在执行前：模型主动申请业务知识/结构目录两个 Tool，由 Graph 审核；最多 3 次模型调用、2 次 Tool、1 次修复。未变化候选、不可修复错误和预算耗尽终止；合法空结果不触发修复，权限、口径和基线边界不放宽。

## 配置与验收

默认 `COMMERCE_SQL_ENABLED=false`。准备独立 commerce_query 角色后再启用，COMMERCE_QUERY_URL 可显式设置 `jdbc:postgresql://postgres:5432/commerce`，本机运行改成本机地址；缺省使用应用 URL，但账号仍独立。COMMERCE_QUERY_PASSWORD 对应只读角色密码。初始化走 [PG 部署入口](postgresql-deployment.md)，普通启动不执行 DDL。

真实 PG 测试开关 COMMERCE_PG_AGENT_IT=true，专用地址 127.0.0.1:15439/commerce_agent_test。见 [第 3 组验收](superpowers/reports/2026-12-20-postgresql-group-3-acceptance.md)。模型与向量边界使用显式替身，不能据此宣称真实模型、pgvector 检索及知识发布质量已验收。
