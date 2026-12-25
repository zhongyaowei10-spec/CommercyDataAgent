# PostgreSQL 迁移第 2 组验收

2026-12-20，`main` 分支，范围为 `migrate-to-postgresql-pgvector` 的 2.1–2.3。遵守根 AGENTS.md，主智能体在唯一工作目录顺序执行、验证和自查，未创建子智能体、worktree 或独立 Plan，未提交及推送。第 1 组及此前的未提交改动保留。

## 实现范围

- 业务 Mapper 改用 PG 方言。分类/商品/SKU 以 `INSERT ... RETURNING id` 原子返回主键，使用 MyBatis affectData 与缓存刷新；CatalogService 不再调用连接级 lastId。
- 保留 Map 接口的驼峰字段，显式引用 SQL 别名。金额仍为 BigDecimal/numeric，主键、布尔、Instant 和枚举通过真实 Mapper 往返验证。
- 会话、轮次及 SQL 审计的 JSON 参数显式转 jsonb，保留 SQL NULL、JSON null 与原始十进制值；没有引入全局 stringtype 放宽、JSON 拼接或新数据库访问框架。
- 知识草稿条目/规则及索引登记使用具体冲突目标的 ON CONFLICT，租约与支付有效期采用 PG interval。退款审核由 UPDATE JOIN 转为 UPDATE FROM，权限条件、状态与受影响行数语义保持。
- 新增 V005 前向迁移，为账号、分类名称及业务编码建立 lower 唯一索引，账号查询规范化比较。V001–V004 不改写。ASCII 编码不区分大小写，不宣称复刻所有 MySQL 重音/排序规则。
- AnalyticsMapper 使用显式北京时间分组与 text 标识符，不依赖会话时区。筛选仍为真实时间的半开区间，退款、支付、订单去重、成交快照与组合指标算法不变。
- 保留库存/订单锁顺序、Read Committed、条件更新和资金失败提交边界，不增加自动重试、并行执行或业务状态。原三类业务测试改连真实 PG，而非删除其断言。
- 正常新增迁移占用 V005，因此将只用于测试的故意失败脚本改为 V999，并更新第 1 组回滚测试断言，防止与真实迁移撞版本。

## TDD 与验证

核心数据库兼容测试先运行 RED，真实 PG 报告 LAST_INSERT_ID/分钟表达式不可用、jsonb 不接受 varchar、ON DUPLICATE 和反引号语法错误，随后修改实现。最初的测试 getter 编译错误不作为有效 RED。原库存约束断言改为严格验证 PG SQLSTATE 23514，保持“违反约束必须拒绝”的业务断言。

真实测试环境为 PostgreSQL `18.7 (Debian 18.7-1.pgdg13+2)`、pgvector `0.8.7`，与第 1 组固定镜像 digest 一致。使用 JDK 21.0.13.1+2、既有 MyBatis/Graph/模型版本，没有升级依赖。

| 验证类 | 通过数 | 主要证据 |
|---|---:|---|
| PostgresBusinessMapperTest | 4 | 主键/Map 字段、9999999999.99 售价、JSON 大额 123456789012345678.99 与 null、时间、草稿条目及指标规则 upsert、大小写唯一性 |
| InventoryServiceTest | 7 | 幂等库存调整、目录关联、期初与余额约束、错误流水拒绝、停用与权限 |
| CommerceLifecycleTest | 5 | 失败支付/退款、显式重试、支付/退款不重复计费、关单释放、支付过期和收货时刻 |
| CommerceConcurrencyTest | 5 | 最后一件库存竞争、失败尝试提交及同键不重试、超时关闭、并发支付只扣减一次、快照插入失败全事务回滚 |
| PostgresAnalyticsTest | 4 | 固定账本、北京时间分组、筛选/明细、半开区间、规则试算和空/零基期 |

上述 25 项真实 PG 测试均通过。交易测试中的模型与旧 Milvus Bean 使用显式替身，模拟资金网关用于确定性成功/失败及调用次数判断。数据库、MyBatis、事务代理、锁、唯一约束和查询均为真实实现，不能将本轮结果解释为向量或真实 Agent 的质量成绩。

经营数值证据来自同一固定核心账本的隔离 evaluation_facts 副本。全账本实付 `1095.00`、退款 `279.00`、支付订单 `9`。北京时间 12 月 9 日实付 `537.00`，家居 `417.00`，相同条件成交明细求和为 `417.00`。12 月 10 日实付 `210.00`，退款单独为 `189.00`。秒级区间验证跨日支付 `318.00` 起点包含、终点排除。将时间口径改成下单时刻的独立草稿把该 `318.00` 移至前一日，原生效查询不变。

经营测试会话设为 America/Los_Angeles，日分组仍按 Asia/Shanghai。无交易区间汇总 0、明细与趋势为空。零基期对比保留绝对差额、百分比 null 和原因，不改变参考值使测试通过。草稿测试复制已发布实体，避免直接修改 MyBatis 一级缓存中的同一对象。

最终验证命令及结果

- `COMMERCE_PG_BUSINESS_IT=true`，JDK21 执行 `./backend/mvnw.cmd -f backend/pom.xml test`，332 项，260 通过、72 环境跳过、0 失败、0 错误。包括最新 Mapper/指标规则更新断言及 25 项 PG 业务/经营测试。
- 因新增 V005，在同一专用容器新建 `commerce_foundation_test` 并准备既有角色的 schema/授权，设置 `COMMERCE_POSTGRES_IT=true` 定向执行 `BusinessMigrationTest`，10/10 通过，覆盖全新 V001–V005 初始化、权限、幂等、账本及 V999 故意失败回滚。该 10 项独立结果不算入上述全量的通过数，未把环境跳过伪装成通过。
- Flyway 查询显示业务测试库 001–005 全部成功。隔离 evaluation_facts 测试表、RACE 测试订单明细和注入的 `pg_test_snapshot_failure` 约束均已清理，检查计数为 0。
- `openspec validate migrate-to-postgresql-pgvector --strict`、`git diff --check` 及本轮新增文档/Java/SQL 尾部空白检查通过。历史 MySQL 迁移源不改写。

## 主智能体 Java 自查与 L4 检查

按 java-code-review 由主智能体自查，范围为本轮九个 Mapper、CatalogService、V005、三个已转换业务测试、新增 Mapper/经营测试和回滚夹具版本调整，复用未变化的第 1 组检查结果。核对正确性、安全、数据库、事务、并发、架构和测试检查表，没有分派 Review。

重点跟踪新增主键→库存 OPENING、订单→历史→预占→快照、锁订单→支付事件→库存扣减、退款审核→资金尝试→库存恢复的原子边界。使用无外层测试事务的并发/故障测试证明真实提交和回滚，未用 mock 绕过这些环节。RETURNING 明确 affectData 并刷新缓存，JSON 使用绑定参数，权限及状态谓词保留。

本次审查范围内未发现未解决的阻断问题。保留普通 PG 元数据可见性与已有角色边界，未开放运行角色 DDL，测试故障注入仅用本轮隔离库的迁移身份，清理精确匹配本轮创建的容器与匿名卷。

## 环境重建及剩余范围

在仓库根目录、JDK21 环境先确保专用容器名称和 15439 端口空闲。密码仅为临时测试凭据，容器初始化就绪后再执行初始化命令。

```powershell
$mount = "type=bind,source=$($PWD.Path)/scripts/postgresql/001-bootstrap.sql,target=/docker-entrypoint-initdb.d/001-bootstrap.sql,readonly"
docker run -d --name commerce-pg-business-it `
  --label commerce.task=migrate-to-postgresql-pgvector-group-2 `
  -p 127.0.0.1:15439:5432 `
  -e POSTGRES_DB=commerce_business_test -e POSTGRES_USER=business_bootstrap `
  -e POSTGRES_PASSWORD=bootstrap-test -e COMMERCE_PG_MIGRATION_PASSWORD=migration-test `
  -e COMMERCE_DB_PASSWORD=app-test -e COMMERCE_QUERY_PASSWORD=query-test `
  -e COMMERCE_REFERENCE_PASSWORD=reference-test -e COMMERCE_FACTS_PASSWORD=facts-test `
  -e COMMERCE_EVAL_QUERY_PASSWORD=eval-query-test --mount $mount `
  pgvector/pgvector:0.8.7-pg18-trixie@sha256:ab49524d18df7200b74ac9a475e1db6297fc1eb57da4c214c63d10ecc4b754fa
docker exec commerce-pg-business-it pg_isready -U business_bootstrap -d commerce_business_test
$env:COMMERCE_PG_URL = 'jdbc:postgresql://127.0.0.1:15439/commerce_business_test'
$env:COMMERCE_PG_MIGRATION_PASSWORD = 'migration-test'
.\scripts\initialize-postgres.ps1 -Database commerce_business_test -Apply
$env:COMMERCE_PG_BUSINESS_IT = 'true'
.\backend\mvnw.cmd -f backend/pom.xml -Dtest=PostgresBusinessMapperTest,CommerceLifecycleTest,CommerceConcurrencyTest,InventoryServiceTest,PostgresAnalyticsTest test
```

本次结束仅停止并删除标签为本组的 `commerce-pg-business-it` 及其匿名测试卷，未改动旧 MySQL/Milvus 数据卷或其他 DataAgent 项目容器。

只完成清单 2.1–2.3。第 3 组仍负责 Agent PG AST/函数白名单、授权目录和只读执行器，第 4 组负责实际 pgvector 索引及发布，第 5 组负责评测 Mapper 和运行流程。Milvus 编译依赖暂留，没有声称 Agent/评测全链路已可用。前端与 Python Worker 未改动、未重复测试，完整真实模型与 UI 部署验收仍按后续清单执行。
