# PostgreSQL 基础环境与初始化

迁移变更 `migrate-to-postgresql-pgvector` 第 1 组交付基础环境、权限、结构与种子，第 2 组完成 [业务 SQL 与事务适配](postgresql-business-sql.md)，第 3 组完成 [Agent PG 方言与受限执行](postgresql-agent-sql.md)，第 4 组完成 [pgvector 检索与知识发布](postgresql-vector-publication.md)。第5组完成 [评测基线、任务及报告适配](agent-evaluation-runtime.md)，第6组完成默认部署、恢复和入口冒烟；真实模型质量留第7组。

## 已固定版本

- PostgreSQL 18.7，镜像内 `server_version` 为 `18.7 (Debian 18.7-1.pgdg13+2)`。
- pgvector 0.8.7，镜像 `pgvector/pgvector:0.8.7-pg18-trixie@sha256:ab49524d18df7200b74ac9a475e1db6297fc1eb57da4c214c63d10ecc4b754fa`。
- PostgreSQL JDBC 42.7.14、Flyway core/PG 模块及 Maven 插件 12.4.0，由现有 Spring Boot 4.1.3 依赖管理解析。JDK 21、Graph 2.0.3.0、Spring AI 2.0.3 与 MyBatis starter 4.0.0 不变。
- 默认 Compose 无 MySQL、Milvus、etcd，第 4 组已移除 Milvus 编译依赖及客户端，不再需要旧服务健康探测。

## 初始化空白本地环境

在仓库根目录和 JDK 21 环境执行。示例仅用于本地开发，密码通过环境变量注入，实际部署应替换，运行应用不持有引导及迁移密码。

```powershell
# .env配置供Compose使用；Flyway需要当前进程中的迁移密码
$env:COMMERCE_PG_MIGRATION_PASSWORD='commerce-migration-local'
docker compose -p commerce-dataagent up -d --wait postgres
.\scripts\postgres-environment.ps1 -ProjectName commerce-dataagent -Action Initialize
.\scripts\postgres-environment.ps1 -ProjectName commerce-dataagent -Action Initialize -Apply
# 构建前端、Maven package后，再启动应用
docker compose -p commerce-dataagent up -d --build --wait app
```

默认只展示目标，`-Apply` 执行 `mvnw -Ppostgres-init flyway:migrate`。命令检查显式数据库名与 JDBC URL 一致，只接受 `commerce` 或 `commerce_...` 的明确本项目目标，缺少迁移凭据或初始化失败则返回失败。不自动载入 `.env` 到 PowerShell，若 Compose 使用自定义密码需给上述环境变量设置相同值。

`scripts/postgresql/001-bootstrap.sql` 只由全新容器的管理员入口执行一次，负责角色、schema、权限和 vector 扩展，不是运行期脚本。已有数据卷不会重新运行该入口，修改环境变量不会自动修改既有数据库密码。数据库健康包含 vector 扩展就绪检查，不等同于应用业务已就绪。

应用的 Flyway 默认关闭，使用 `commerce_app`。迁移身份在初始化命令中单独使用，禁止将其填入应用运行账号。PG 的活跃迁移位置为 `db/migration/postgresql`，包括最终结构、授权视图和初始知识。演示种子位于 `db/seed/postgresql`，由显式初始化 profile 加载，正常重启不重复执行。

旧 MySQL V001–V016 原字节移至 `db/history/mysql`，原校验和清单保存在 PG 目录的 `source-manifest.json`。旧 demo 夹具保留作历史来源，不在当前默认扫描位置，不将 MySQL Flyway history 复制进新库。

## 权限矩阵

| 角色 | 可访问对象 | 禁止事项 |
|---|---|---|
| 引导管理员 | 仅空白环境的角色/schema/扩展准备 | 不作为应用运行身份 |
| `commerce_migrator` | 拥有六个固定 schema，执行结构及种子迁移 | 非超级用户，无建角色或数据库权限，不供普通 API 使用 |
| `commerce_app` | commerce、knowledge、evaluation 必要 DML 与 analytics_query 只读 | 无 schema CREATE、TEMP、迁移 history 写入及角色提权 |
| `commerce_query` | analytics_query 授权视图 SELECT | 不读基础业务、知识或评测表，不写入、不建表、不切换管理角色 |
| `commerce_facts` | 已准备 evaluation_facts 表的 DML | 不建表、不读线上基础表或评测标准 |
| `commerce_reference` | evaluation_query 已授权视图 SELECT | 不读事实基础表、线上数据或评测标准，不写入 |
| `commerce_eval_query` | evaluation_query 已授权视图 SELECT | 与参考角色独立凭据，不能读取参考答案或访问线上数据 |

PG 基础系统元数据仍按数据库机制可见，不声称封禁所有系统目录。真正敏感目录、服务器文件函数、表及权限提升需要真实权限拒绝；第 3 组另以 Agent 目录、AST 白名单及执行前有效授权核验收紧候选查询范围。

权限由 schema USAGE、对象 GRANT、默认权限、无角色继承关系及数据库 PUBLIC 权限回收共同实现，不能只靠 `search_path` 或只读标志。查询角色即使关闭默认只读标志也不获得写权限。授权视图 owner 为迁移角色，表字段显式列出，基础隐私字段不在视图中。

第5组已实现 evaluation_facts/evaluation_query 冻结基线、封存与独立参考账号，具体准备和登记见 [评测运行说明](agent-evaluation-runtime.md)。固定核心账本 PG 夹具位于 `backend/src/test/resources/evaluation/postgresql/golden-v1-ledger.sql`，测试仅在空白隔离事实表加载，不向日常 commerce 表插入。原账本标准为实付 1095.00、退款 279.00、支付订单 9，不代表真实 Agent 的正确率。

## 重启、失败与恢复

重新执行初始化命令会验证 Flyway history，并且不重复执行已完成种子。管理员已修改字段口径、草稿或新增业务数据时，重启和 migrate 不覆盖这些数据。固定 ID 演示种子已推进主键序列，后续新增记录不会撞种子 ID。

初始化失败时停止后续启动，先检查失败摘要。PG 事务保证失败结构变更回滚，禁止自动 clean、repair 或覆盖 history 绕过失败。普通应用启动不包含 DROP/TRUNCATE，不会清空旧数据。

第6组提供下述显式运维入口，默认演练，-Apply才修改。所有旧环境与卷保留；禁止宽泛 down -v。

## 验证

真实集成测试入口为 `BusinessMigrationTest`，显式设置 `COMMERCE_POSTGRES_IT=true`，仅连接专用容器 `commerce-pg-foundation-it` 的 `127.0.0.1:15439/commerce_foundation_test`。测试所需本地密码和引导环境见类及验收报告，不使用真实业务凭据。测试包含 schema 权限、关闭只读标志后的写拒绝、参考角色、初始化幂等、序列、库存约束、中文注释、MyBatis 账号映射及固定账本。

```powershell
$env:COMMERCE_POSTGRES_IT = 'true'
.\backend\mvnw.cmd -f backend/pom.xml -Dtest=BusinessMigrationTest,AgentKnowledgeSeedTest test
```

CommerceLifecycleTest、CommerceConcurrencyTest、InventoryServiceTest 已在第 2 组转换为 PG，并增加 Mapper 与经营账本测试。第 3 组将 SqlCatalogTest、ReadOnlyQueryClientTest、SqlAgentGraphTest、ChatSqlAgentIntegrationTest 转为真实 PG，设置 COMMERCE_PG_AGENT_IT=true，后两类使用显式模型及向量替身。第5组已将评测集成测试转为真实 PG/pgvector，开关 COMMERCE_PG_EVAL_IT=true；保留原断言及全部100题，不把环境跳过计入通过。

第 3 组追加 V006，保留早期目录并发布 PG-S1；应用连接初始化固定 UTC，Agent 查询仍用独立只读连接。COMMERCE_SQL_ENABLED 默认 false，准备角色和目录后显式启用，配置说明见 Agent 协议文档。

第 4 组追加 V007–V009，按维度建立向量表并登记不可变检索空间，运行账号无建表及修改空间身份权限。初始为 64/1536 维，其他维度先用 prepare-pgvector-space.ps1 的演练/Apply 入口准备。COMMERCE_EVAL_WORKER_ENABLED 默认 false；健康接口区分 PG、向量空间、知识、Embedding 和可选 Worker。真实向量/发布测试开关 COMMERCE_PG_VECTOR_IT=true，仅连接专用 commerce_agent_test，具体命令见本组验收。

第 2 组追加 V005 大小写唯一性迁移，原 V001–V004 未改写。

商城购买流程第 1 组追加 V010（`accounts.nickname`、`accounts.credentials_version`，迁移前检查 `LOWER(username)` 重名并直接失败，不自动重命名或合并账号）与 V011（`customer_addresses` 及 `(owner_id) WHERE is_default` 部分唯一索引）。两表只对 `commerce_app` 授权，查询、评测参考与事实角色没有新权限；既有迁移与种子不改写。接口与校验见 [顾客账号、会话与地址簿接口说明](storefront-account-api.md)。事务失败测试夹具使用独立 V999，避免与正常前向迁移版本冲突，默认初始化不扫描该失败夹具。

第 2 组追加 V012：`products.revision` 用于商品编辑的图片关联保护，`media_assets` 保存稳定资产身份、实际格式、尺寸、摘要、状态与上传者，`product_media` 保存商品图片关联、顺序与主图；`(asset_id)` 唯一与 `(product_id) WHERE is_primary` 部分唯一索引由数据库兜底。新表只授予 `commerce_app` 增删改查，查询、评测参考与事实角色无新权限；迁移开头检查重名表或已有 revision 列并直接失败。文件不在 PG 中，Compose 使用独立 `media-data` 卷挂载到 `/var/lib/commerce/media`，Dockerfile 预建目录并交给 UID 10001；备份恢复须同时覆盖数据库元数据与文件卷，详见 [商品图片说明](product-media.md)。

第 4–6 组追加 V015（登录顾客购物车 `(owner_id, sku_id)` 唯一、顾客级串行锁）、V016（限时结算预览、预览条目与幂等提交）与 V017（移除预览条目对购物车条目的实时外键，保留历史快照字段）。这些表只授予 `commerce_app` 增删改查；查询、评测参考与事实角色无新权限。关键词按普通文本转义，分页有界，时间范围按 Asia/Shanghai 左闭右开。

第 3 组追加 V013（`categories.sort_order` 与排序索引）和 V014（演示商品图片幂等登记）。V013 已有列时直接失败，不改写原分类顺序语义；V014 按 objectKey 冲突跳过，只关联既有演示商品，不重置后续运营替换的图片、主图或商品修订号。Dockerfile 会把 `demo/media/` 装入新建图片卷；既有卷需先运行 `scripts/seed-demo-media.ps1 -MediaDirectory <目录>` 演练并核对摘要，再以 `-Apply` 复制。公开目录与后台查询契约见 [商品目录与后台查询接口](storefront-catalog-api.md)。

主库与图片卷的配对备份、非空目标拒绝、隔离恢复与缺图核对使用 `scripts/storefront-media-backup.py`（`backup` / `check-target` / `restore` / `verify`）；演练记录见 [第 7.2 组恢复报告](../reports/2026-12-23-7.2-backup-restore.md)。

## 第6组：备份、空库恢复与精确重置

`postgres-environment.ps1` 要求 commerce- 开头的明确项目名，解析本仓库Compose配置并检查容器的项目/服务/工作目录、PG挂载及卷标签。Reset只移除该项目app/postgres容器和精确postgres-data卷，不调用全局清理，不启动或清理其他项目。先演练，再核对实际完整卷名执行；Reset影响该卷全部数据库，Apply前列出实际库名。

备份和恢复前停止app、暂停外部写入与任务分派。默认操作主库commerce，独立基线需逐库指定Database备份；pg_dump不是整实例或角色密码备份。备份文件不能已存在，恢复文件必须存在，恢复只允许已有受控引导的空目标库，拒绝覆盖业务表。PG及扩展、角色密码必须由匹配版本配置重新引导；归档保留原对象owner/ACL，不能改用app账号restore。

```powershell
docker compose -p commerce-dataagent stop app
.\scripts\postgres-environment.ps1 -ProjectName commerce-dataagent -Action Backup -BackupFile .superpowers/main.dump
.\scripts\postgres-environment.ps1 -ProjectName commerce-dataagent -Action Backup -BackupFile .superpowers/main.dump -Apply
# 每份已配置基线独立保存；不能认为主库备份含基线事实/向量
.\scripts\postgres-environment.ps1 -ProjectName commerce-dataagent -Action Backup -Database commerce_eval_golden -BackupFile .superpowers/golden.dump -Apply

# 此步骤会删除本项目PG卷全部内容，仅用于已明确授权丢弃的环境
.\scripts\postgres-environment.ps1 -ProjectName commerce-dataagent -Action Reset
.\scripts\postgres-environment.ps1 -ProjectName commerce-dataagent -Action Reset -ExpectedVolume commerce-dataagent_postgres-data -Apply
docker compose -p commerce-dataagent up -d --wait postgres
# 二选一：空库Initialize重建种子；或Restore恢复原记录，不能先Initialize再覆盖恢复
.\scripts\postgres-environment.ps1 -ProjectName commerce-dataagent -Action Restore -BackupFile .superpowers/main.dump -Apply
.\scripts\prepare-evaluation-database.ps1 -ProjectName commerce-dataagent -Database commerce_eval_golden -Apply
.\scripts\postgres-environment.ps1 -ProjectName commerce-dataagent -Action Restore -Database commerce_eval_golden -BackupFile .superpowers/golden.dump -Apply
```

restore使用单事务、出错即停；损坏归档失败后不启动app，核对空库状态或从可信备份重试。恢复成功后核对schema/Flyway版本、数量与金额、active规则/空间、角色权限及封存基线，最后启动app。历史标准/成绩和未完成任务保留，重启按原中断语义处理，不自动重跑。备份只含数据库对象，模型配置、端点及凭据应由部署环境另外安全保管。跨版本回退需恢复匹配的应用与PG归档，不提供MySQL反向转换。

### 新建评测库

```powershell
.\scripts\prepare-evaluation-database.ps1 -ProjectName commerce-dataagent -Database commerce_eval_golden
.\scripts\prepare-evaluation-database.ps1 -ProjectName commerce-dataagent -Database commerce_eval_golden -Apply
$env:COMMERCE_PG_URL='jdbc:postgresql://127.0.0.1:5433/commerce_eval_golden'
.\scripts\initialize-postgres.ps1 -Database commerce_eval_golden -Apply
.\scripts\prepare-evaluation-baseline.ps1 -Database commerce_eval_golden -Container commerce-dataagent-postgres-1 -Apply
```

新库工具只创建明确命名的commerce_eval_库，在事务中重放库内边界，复用已受控创建的全局非特权角色；已存在库拒绝覆盖。创建数据库与库内引导分开执行，后者失败保留新库待核查，不误报就绪。Restore已有归档时跳过Flyway/种子/事实装载，只准备空库边界。清单、服务端baseline配置、索引准备和登记见 [评测运行](agent-evaluation-runtime.md)。

### 旧卷清理是独立步骤

验收新环境后才考虑旧卷，按精确项目和完整名称执行 `remove-legacy-volume.ps1`。仅接受该项目标签的mysql-data/milvus-data/etcd-data，仍被任何容器引用即拒绝；不会删除新PG卷，不自动查找并批量删除旧卷。

```powershell
.\scripts\remove-legacy-volume.ps1 -ProjectName commerce-old -VolumeName commerce-old_mysql-data
# 核对卷名/归属和备份后，显式追加-Apply；本次没有删除任何实际旧卷
```

### 可选Worker与无模型运行

默认不启动Worker，COMMERCE_EVAL_WORKER_ENABLED=false；健康返回worker=DISABLED。商城/看板/知识草稿继续可用。无Embedding/生成模型凭据时明确报告未配置，知识构建/Agent生成不可用，不伪装为就绪。启用Worker前配置令牌和评判模型，再对同一明确项目使用 `docker compose -p commerce-dataagent --profile evaluation-worker up -d --build evaluation-worker`；app不依赖Worker启动。设置enabled=true后需重建app环境配置。评分失败不阻断商城，不代表评分通过。

第6组实际重置/恢复、HTTP冒烟及浏览器结果见 [验收记录](superpowers/reports/2026-12-20-postgresql-group-6-acceptance.md)。第7组仍须执行真实Embedding/生成/Ragas质量验证，不能用确定性替身或旧Milvus成绩代替。

隔离工程冒烟启动app时使用 `docker compose -f compose.yaml -f compose.smoke.yaml -p commerce-pg-smoke-test up -d --build --wait app`。该覆盖文件固定测试profile和test-agent-v1/test-hash-v1身份，并清空远程模型凭据，避免本机.env的真实模型标签污染替身证据。不要用于正常部署或质量评分。

真实质量复验使用scripts/agent-live-acceptance.ps1，必须传入明确隔离项目、DatasetVersionId、BaselineId、ManifestHash、OutputFile及匹配标准的AsOf；仅接受已审核发布版本，不改题和标准、不覆盖输出，拒绝测试profile。Ollama已修复，12月21日实际完成1024维Embedding、Agent和Ragas；本批质量仍INCOMPLETE，见[最新实测](superpowers/reports/2026-12-21-postgresql-7.1-real-acceptance.md)。运行时需核对Docker到宿主Embedding的地址、出站代理及1024维表，见[第7组证据](superpowers/reports/2026-12-20-postgresql-group-7-acceptance.md)。

### 观测迁移与日志卷

追加迁移 `V018__observability_trace_links.sql`（`commerce.agent_turns`、`evaluation.evaluation_runs`、`evaluation.evaluation_attempts` 的可空 `trace_id`）与 `V019__observability_debug_session_audit.sql`（授权元数据审计），均由独立迁移账号执行，不改变既有 Flyway 历史与权限；旧记录保持 NULL，外部 trace 删除不级联删除正式证据。Compose 新增独立 `log-data` 卷供 app 与 Worker 写单份持久 JSON 日志，与 `media-data`、`postgres-data` 分离；活动文件 20MiB、14 天/每服务 1GiB 清理与 24 小时 DEBUG 租约由 `scripts/rotate-logs.py --dry-run` 及对应服务执行，Docker console 自身限制 `max-size=1m, max-file=2`。Langfuse 外发默认关闭，凭据只从受控环境注入；`scripts/langfuse-retention.py` 默认 dry-run，仅在真实接收端保留/删除能力核验后才允许 `--execute`。详见 [Agent 执行观测说明](agent-observability.md)。

### 商品图片模型维护窗口切换（V021 / V022）

目标结构与约束见 [图片模型设计](../openspec/changes/simplify-product-image-model/design.md)；历史 `V001`、`V012`、`V014`、`V020` 及其校验和不得修改。普通应用身份继续无 DDL 权限，自动 Flyway 保持关闭。固定顺序如下，每阶段显式指定 `ProjectName`、`Database`、`AppVersion`、`PgUrl`、`ExpectedVolume` 与 `MediaDirectory`：

1. 停止应用写入与相关任务，确认无旧实例服务和活动写入连接，保存成对数据库与图片备份并核对文件摘要及订单基线。
2. 只读预检：`python scripts/product-image-migration.py --phase preflight --url <libpq-url> --user <只读身份> --password <口令> --media-directory <图片目录> --report <报告路径>`；孤儿引用、重复位置、缺主图、状态矛盾或文件缺失必须停止，冗余 `image_url` 只报告差异。
3. 扩展：`scripts/product-image-migration.ps1 -ProjectName <项目> -Phase Expand -AppVersion <新版本> -PgUrl <JDBC> -StopWriteConfirmed -Apply`，仅执行 `flyway:migrate -Dflyway.target=21`，**不会自动继续收缩**；保留 `product_media` 与 `image_url` 供停写只读验证。
4. 在不对外接收请求的状态启动匹配新版本应用，用只读接口验证商品主图、图库、分类可见性与旧 URL；不在待回退副本上执行有副作用冒烟。
5. 只读验证通过后停掉验证进程，执行 `-Phase Contract -StopWriteConfirmed -Apply`（`flyway.target=22`，删除 `product_media` 与 `products.image_url`），再启动最终应用，健康检查与只读冒烟通过后开放写入。
6. 若扩展或收缩在开放写入前失败，恢复维护窗口配套备份与旧版应用；开放写入后故障需先停写并保存故障时新结构数据库与图片副本，优先前向修复。确需回退时，在隔离目标保存副本并运行 `python scripts/product-image-reverse.py --url <libpq> --user commerce_migrator --password <口令> --expected-database <库名> --execute`，重建旧图库、主图 URL、授权与 Flyway 版本状态，核对新增订单、图片和修订号后再切换旧应用；反向转换失败继续保持停写，不得用维护前快照覆盖新增交易。
