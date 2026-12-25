# PostgreSQL 迁移第 1 组验收

2026-12-20，`main` 分支，范围为 `migrate-to-postgresql-pgvector` 的 1.1–1.3。遵守根 AGENTS.md，在唯一仓库由当前主智能体顺序开发、测试和自查，未创建 worktree、克隆或子智能体，未提交或推送。此前已有的评测归档交接文档保持原状。

## 交付与版本

- 默认 Compose 仅声明 app、postgres 和可选 evaluation-worker，无 MySQL、Milvus、etcd 服务，数据库卷为独立 `postgres-data`，不复用旧卷。应用配置改为 PG，独立迁移命令负责 Flyway，应用运行身份无 DDL 权限。
- 真实镜像为 `pgvector/pgvector:0.8.7-pg18-trixie@sha256:ab49524d18df7200b74ac9a475e1db6297fc1eb57da4c214c63d10ecc4b754fa`，`server_version` 实际返回 `18.7 (Debian 18.7-1.pgdg13+2)`，扩展返回 `0.8.7`。
- JDK 21.0.13.1+2、PostgreSQL JDBC 42.7.14、Flyway core/PG 模块/Maven 插件 12.4.0。保留 Spring Boot 4.1.3、Graph 2.0.3.0、Spring AI 2.0.3 和 MyBatis starter 4.0.0。
- 重建原 V001–V016 最终结构，共 44 张业务/知识/评测表与 13 个授权视图。旧脚本原字节移至 `backend/src/main/resources/db/history/mysql/`，16 个 SHA256 与 `source-manifest.json` 一致，旧 Flyway history 和运行数据未搬迁。
- 结构及知识在 `db/migration/postgresql`，演示种子在 `db/seed/postgresql`，固定核心账本 PG 测试夹具单独存放，不混入日常交易。主键序列已推进，种子由 Flyway history 保护，不覆盖管理员维护内容。
- `scripts/postgresql/001-bootstrap.sql` 创建六个固定 schema 与六个受限角色，撤销 PUBLIC 数据库/公共 schema 权限并区分线上查询、隔离事实准备与参考查询。
- 新增 `scripts/initialize-postgres.ps1` 和 Maven `postgres-init` profile。无 Apply 时只展示目标，执行前核对数据库名与 JDBC URL，禁止 Flyway clean，不在应用启动时清库。使用环境变量传递迁移密码，不通过命令行参数回显。

## 验证证据

核心初始化和权限采用 TDD。首次测试在容器未启动时得到连接拒绝，该结果不作为有效 RED。启动专用容器后再次运行，确认在缺少 `classpath:db/migration/postgresql` 时失败，再落地迁移与权限实现。最终不是靠删除或跳过原业务断言获得通过。

- 真实 PG 定向执行 `COMMERCE_POSTGRES_IT=true`，`mvnw -f backend/pom.xml -Dtest=BusinessMigrationTest,AgentKnowledgeSeedTest test`，11 项通过，其中 BusinessMigrationTest 10 项真实数据库测试，知识种子 1 项。原 BusinessMigrationTest 的库存、中文注释等验证转换为 PG，原共用数值读取契约保留。
- JDK21 执行 `./backend/mvnw.cmd -f backend/pom.xml test`，322 项中 245 通过、77 环境跳过，0 失败、0 错误。其余 MySQL 业务/评测集成路径尚待所属组转换，跳过不计为 PG 迁移验收通过。
- 最后将事务失败测试加强为真实 Flyway 失败迁移后，定向重跑 BusinessMigrationTest，10/10 通过。故意 V005 建表后除零，日志确认 changes successfully rolled back，失败表不存在且 history 不含成功的 005。失败脚本只在 test resources 的独立位置，默认初始化不扫描。
- PG 测试核对发布种子及目录、重复 migrate 后管理员修改保留、账户仍为 5 个、期初库存不重复、主键生成、库存约束、表列注释和现有 AccountMapper 的真实 MyBatis 映射。
- 固定账本在独立 evaluation_facts 副本执行，实付 `1095.00`、退款 `279.00`、支付订单 `9`。普通 commerce.order_events 仍为零。此为账本与数据初始化核验，不是模型执行成绩。
- 权限测试覆盖合法视图读取，关闭默认只读后仍拒绝视图写入、基础表/知识/评测标准读取、schema CREATE、TEMP、管理角色切换和服务器文件函数。应用不能 DDL/建角色/提权，事实准备身份不能读线上表，评测与参考身份只能读取授权隔离视图。
- 初始化命令以专用库 `commerce_foundation_test` 重复执行成功，Flyway 验证 4 个迁移并报告无待执行项。错误的显式数据库名被拒绝，未执行迁移。`docker compose config --quiet` 通过。
- 检查 16 个历史脚本校验和、OpenSpec strict 和 diff 空白。新增/修改文件无尾部空白。

## 主智能体自查与 L4 专项

使用 java-code-review，由当前主智能体自查，未分派子智能体。范围为本组 pom/配置、Flyway/种子、引导角色、视图、初始化脚本、BusinessMigrationTest 和文档，结合数据库、安全、事务与测试检查表。

核对迁移/应用/只读身份分离、默认授权、PUBLIC/TEMP/继承权限、视图敏感字段、Flyway history 防护、参数与目标校验、精确初始化位置、事务失败回滚、固定主键和旧脚本保留。在本次审查范围内未发现未解决的阻断问题。

自查过程中将通用事务回滚测试加强为 Flyway 实际失败迁移，确认 history 与结构均不误报成功，相关测试复验通过。正常初始化不提供 clean/repair 或删除旧卷，真实权限不单靠默认只读标志，运行角色无 schema CREATE。

## 运行范围及剩余工作

Milvus 编译库因现有适配器直接依赖而暂留，第 4 组转换后删除。默认部署已无需该服务，但完整应用的业务 Mapper、PG Agent 方言、知识索引、健康聚合及评测仍待第 2–5 组，未声称已经全链路可用。第 6 组仍负责完整重置入口及应用部署冒烟。

本次未运行前端、Worker、真实生成或语义 Embedding 测试，相关实现没有修改。完整真实模型验收由 7.1 负责。PG 的正常系统元数据可见性不等于越权，Agent 对系统对象的语法白名单由第 3 组实现。

测试容器仅为本轮创建的 `commerce-pg-foundation-it`，带 `commerce.task=migrate-to-postgresql-pgvector-group-1` 标签，专用端口 15439、数据库 commerce_foundation_test，使用代码内明确的本地测试账号。验证后只清理标签匹配的本轮容器与其匿名测试卷，旧 MySQL/Milvus 和其他项目资源不修改。测试日志位于被忽略的 `.superpowers/pg-group1-*.log`，摘要和重建方法见本文及 `docs/postgresql-deployment.md`。

## 专用测试环境重建命令

从仓库根目录、JDK 21 环境执行，先确保容器名和端口空闲。以下密码只属于全新临时测试库，不是运行环境凭据。容器启动后等 `pg_isready` 成功再执行测试。

```powershell
$mount = "type=bind,source=$($PWD.Path)/scripts/postgresql/001-bootstrap.sql,target=/docker-entrypoint-initdb.d/001-bootstrap.sql,readonly"
docker run -d --name commerce-pg-foundation-it `
  --label commerce.task=migrate-to-postgresql-pgvector-group-1 `
  -p 127.0.0.1:15439:5432 `
  -e POSTGRES_DB=commerce_foundation_test -e POSTGRES_USER=foundation_bootstrap `
  -e POSTGRES_PASSWORD=bootstrap-test -e COMMERCE_PG_MIGRATION_PASSWORD=migration-test `
  -e COMMERCE_DB_PASSWORD=app-test -e COMMERCE_QUERY_PASSWORD=query-test `
  -e COMMERCE_REFERENCE_PASSWORD=reference-test -e COMMERCE_FACTS_PASSWORD=facts-test `
  -e COMMERCE_EVAL_QUERY_PASSWORD=eval-query-test --mount $mount `
  pgvector/pgvector:0.8.7-pg18-trixie@sha256:ab49524d18df7200b74ac9a475e1db6297fc1eb57da4c214c63d10ecc4b754fa
docker exec commerce-pg-foundation-it pg_isready -U foundation_bootstrap -d commerce_foundation_test
$env:COMMERCE_POSTGRES_IT = 'true'
.\backend\mvnw.cmd -f backend/pom.xml -Dtest=BusinessMigrationTest,AgentKnowledgeSeedTest test
```

确认 Docker run 成功且标签匹配后，才可针对这个精确测试容器执行 `docker stop commerce-pg-foundation-it` 和 `docker rm -v commerce-pg-foundation-it`，不清理旧容器、项目卷或外部环境。
