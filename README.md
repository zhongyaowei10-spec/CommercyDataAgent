# CommerceDataAgent

CommerceDataAgent 的顾客端和管理后台由同一个 Spring Boot 应用提供，存储统一为 PostgreSQL 18.7 + pgvector 0.8.7。

## 当前交付状态

以下按当前 OpenSpec 清单及已有验收记录核对，不表示所有外部服务已在本机运行。

| 范围 | 进度 | 当前能力与边界 |
| --- | --- | --- |
| 单商家商城购买流程 | 23/23 | 游客搜索和详情、注册和地址簿、持久化购物车、结算预览与幂等提交、订单查询、模拟支付、手工发货、收货及未发货整单退款；后台商品、图片与库存维护 |
| PostgreSQL + pgvector 迁移 | 22/22 | 业务、Agent 授权查询、知识发布和隔离评测已迁移；任务完成不代表模型质量全部达标，真实结果见下文 |
| 有限 SQL 修复与检索 Tool | 17/17 | ChatAgent 统一入口、SqlAgent 委派、两个受控检索 Tool 和有限修复循环 |
| Agent 执行观测 | 17/20 | 结构化日志、关联、Graph/Tool/修复埋点、Worker 传播和可选元数据导出已实现；5.2、5.3、6.3 的真实 Langfuse 接收、保留与正文删除仍未验证，正文采集保持禁用 |
| 后台页面现场专项 | 5/20 | 单独变更尚未完成，现有交互说明不作为该专项全量验收结论 |

支付与退款使用模拟通道，物流由运营填写运单；当前为人民币、固定免运费、单商家单仓。商品图片存本地持久卷，不要求 MinIO。评测由 Java 执行和对账、可选 Python Ragas Worker 评分；Langfuse 不替代正式评测或数据库审计。

## 项目结构

`CommerceDataAgent/` 是 Git 仓库根目录。

- `frontend/` 管理 pnpm、Vite 和前端测试，下设商城 `shop/`、管理后台 `admin/` 和共享组件 `shared/`。
- `backend/` 管理 Maven，`src/main/` 存放 Java 源码、应用配置与数据库迁移，`src/test/` 存放 Java 测试。
- `docs/` 存放[产品需求](docs/product-requirements.md)、[实现技术栈](docs/implementation-stack.md)、[MVP 测试计划](docs/mvp-test-plan.md)、[顾客账号、会话与地址簿接口说明](docs/storefront-account-api.md)、[商品图片上传、权限与清理说明](docs/product-media.md)、[商品目录与后台查询接口](docs/storefront-catalog-api.md)、[购物车接口与持久化规则](docs/storefront-cart-api.md)、[结算预览与幂等提交协议](docs/storefront-checkout-api.md)和[订单查询分页与交易操作](docs/storefront-order-api.md)。
- `openspec/` 存放项目规格，`tests/` 存放跨模块验收脚本。
- 根目录下的 `Dockerfile` 与 `compose.yaml` 定义应用镜像和本地服务，`docker/` 存放容器依赖的配置。

两端由 Vite 分别构建，并由 Maven 归入同一 Spring Boot 应用的静态资源。

### 后端分层

Java 源码位于 `backend/src/main/java/com/commerce/dataagent`，启动类 `CommerceApplication` 在根包。

- `controller` 接收 HTTP 请求并返回响应，业务接口通过服务层读取和写入数据。
- `service/order` 处理订单与交易事务，`service/analytics` 处理经营分析，`service/knowledge` 处理知识维护与构建，`service/health` 汇总依赖健康状态。
- `integration/embedding` 封装 Embedding 调用及测试实现，`integration/vector` 封装 pgvector 空间校验、构建和精确检索，SQL 通过 MyBatis 执行。
- `job` 放置定时任务入口，通过 Service 编排业务；`security` 放置账号认证与权限检查。
- `domain/rule/analytics` 放置指标校验、业务时间区间及金额计算规则。
- `mapper` 定义 MyBatis 查询、更新和结果映射。
- `domain/entity` 定义以单表业务记录为主体的持久化实体，类名直接使用业务名称（如 `Order`），不加 `Entity` 后缀；`domain/dto` 定义请求及服务层传输类型，`domain/vo` 定义接口返回视图，`domain/po` 定义联表、聚合及裁剪查询投影。
- `config` 放置 Spring 配置，例如安全规则。
- `exception` 放置业务异常及其错误响应。

测试包与生产代码对应。运行 Maven 测试时，`PackageBoundariesTest` 自动检查包职责、依赖方向及包循环；ArchUnit 仅作为测试依赖使用。

## 项目部署

- 新环境请从[首次从空库启动](#首次从空库启动)开始。
- 已有环境请看[修改代码后重新打包部署](#修改代码后重新打包部署)。若有新的数据库迁移，请按[包含数据库迁移的升级](#包含数据库迁移的升级)操作。

### 服务、端口与持久化

推荐从仓库根目录用 Docker Compose 部署。默认只启动 `app` 和 `postgres`，前后端同源，无需另起前端服务器、MySQL、Milvus 或 MinIO。

| 服务 | 作用 | 默认访问与启用方式 |
| --- | --- | --- |
| `app` | 商城、管理后台、Agent、Java 评测编排 | `http://localhost:8080/`，后台 `/admin/`；宿主端口由 `COMMERCE_PORT` 设置 |
| `postgres` | 业务、审计、评测控制及 pgvector | 宿主 `127.0.0.1:5433`；容器间使用 `postgres:5432` |
| `evaluation-worker` | Python Ragas 评分，无数据库凭据 | 可选 `evaluation-worker` profile，内部 `18229`，默认不映射宿主端口 |
| Langfuse | 可选 Agent 调试接收端 | 独立部署/外部服务，本仓库 Compose 不启动；外发默认关闭 |

固定使用 `-p commerce-dataagent`，以免换项目名后误以为原数据丢失。该项目默认创建三个命名卷：

| 卷 | 容器目录 | 保存内容 |
| --- | --- | --- |
| `commerce-dataagent_postgres-data` | `/var/lib/postgresql` | 主库及同实例隔离评测数据库 |
| `commerce-dataagent_media-data` | `/var/lib/commerce/media` | 商品图片，数据库只存元数据与关联 |
| `commerce-dataagent_log-data` | `/var/lib/commerce/logs` | Java 和 Worker 的 JSON 运行日志 |

保留默认容器目录时无需额外挂载配置；若修改 `COMMERCE_MEDIA_DIRECTORY` 或 `COMMERCE_LOG_DIRECTORY`，必须同步修改 Compose 挂载目标及目录权限，否则新目录不受上述卷保护。

### 首次从空库启动

宿主准备 Docker Engine/Desktop 与 Compose 插件、PowerShell **7.3+**、JDK **21**、Node.js 和 **pnpm 10.32.1**。JDK 用于 Maven 构建和独立 Flyway 迁移；Dockerfile 只复制本机已打包的 Jar，**不会代为构建前后端**。

所有命令在仓库根目录执行。先准备配置；已有 `.env` 时保留原配置：

```powershell
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
if (!(Test-Path -LiteralPath .env)) {
    Copy-Item -LiteralPath .env.example -Destination .env
}
# 换成本机实际的 JDK 21 安装目录；本项目开发机的安装位置如下。
$env:JAVA_HOME = Join-Path $HOME '.jdks/jdk-21.0.13.1+2'
$env:PATH = "$env:JAVA_HOME/bin;$env:PATH"
java -version # 必须显示 21；系统默认 Java 8 不能用于构建和迁移
pnpm --version # 使用 frontend/package.json 指定的版本
```

编辑 `.env`，核对应用/PG 端口及引导、迁移、应用和查询账号的密码。默认值仅供本地演示；模型、Worker 与 Langfuse 可以先留空或关闭。Compose 自动读取 `.env`，PowerShell 运维脚本不会把其中的密码自动导入当前进程，因此另行输入与 `.env` 一致的迁移密码：

```powershell
$env:COMMERCE_PG_MIGRATION_PASSWORD = Read-Host '输入与 .env 一致的迁移密码' -MaskInput
pnpm --dir frontend install --frozen-lockfile
pnpm --dir frontend build
.\backend\mvnw.cmd -f backend/pom.xml package -DskipTests
docker compose -p commerce-dataagent config --quiet
docker compose -p commerce-dataagent up -d --wait postgres

# 首条只演练，核对项目、数据库与卷名后再执行 -Apply。
.\scripts\postgres-environment.ps1 -ProjectName commerce-dataagent -Action Initialize
.\scripts\postgres-environment.ps1 -ProjectName commerce-dataagent -Action Initialize -Apply
docker compose -p commerce-dataagent up -d --build --wait app
```

`Initialize` 使用独立迁移身份执行增量迁移及演示种子，自动核对本项目 PG 的宿主映射；普通应用关闭自动 Flyway，没有 DDL 权限。初始化失败应停止启动，不执行自动 `clean`、`repair` 或重置数据。新建媒体卷从镜像带入 `demo/media/` 示例图片，普通重启不会覆盖运营维护的数据或图片。

启动后验证：

```powershell
docker compose -p commerce-dataagent ps
Invoke-RestMethod http://127.0.0.1:8080/api/health # 自定义端口时同步修改
```

访问[商城](http://localhost:8080/)和[管理后台](http://localhost:8080/admin/)，账号见下文。未配模型时可以演示商城、模拟交易与看板；知识构建及问数涉及的依赖会明确提示未配置。

### 修改代码后重新打包部署

适用于已经初始化、**本次没有新增数据库迁移**的环境。在仓库根目录打开 PowerShell 7.3+，保留原 `.env` 和 Compose 项目名 `commerce-dataagent`。如果版本中包含待执行的迁移，请先看[包含数据库迁移的升级](#包含数据库迁移的升级)。

**即使只改了 Vue 页面或 CSS，也要重新打包 JAR 并重建应用镜像。** Vite 生成商城和后台的两个 `dist` 目录，Maven 把它们打进同一个 Spring Boot JAR。Dockerfile 只复制宿主机上已经打好的 JAR，直接执行 `docker compose restart app` 会继续运行旧版本。

#### 日常更新命令

先用 `docker compose -p commerce-dataagent ps -a` 核对原环境的 `postgres` 是否为 `healthy`。若已停止，先执行 `docker compose -p commerce-dataagent up -d --wait postgres`。如果找不到预期的数据库容器或卷，先核对项目名和数据位置。

**首次更新旧环境或不确定数据库版本时**，先在 PowerShell 中按[首次启动](#首次从空库启动)配置 JDK 21 和迁移密码，再只读检查待执行的迁移。即使这次只改了前端，旧库也可能落后于当前后端。

```powershell
$pgAddress = docker compose -p commerce-dataagent port postgres 5432
$env:COMMERCE_PG_URL = "jdbc:postgresql://$pgAddress/commerce"
.\backend\mvnw.cmd -f backend/pom.xml -Ppostgres-init flyway:info
```

如果输出含 `Pending`，转到[包含数据库迁移的升级](#包含数据库迁移的升级)。检查失败时先排查连接和凭据。

```powershell
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
# 换成本机实际的 JDK 21 安装目录。当前终端已配置 JDK 21 时可跳过这两行。
$env:JAVA_HOME = Join-Path $HOME '.jdks/jdk-21.0.13.1+2'
$env:PATH = "$env:JAVA_HOME/bin;$env:PATH"
java -version # 确认显示 21
pnpm --version
docker compose -p commerce-dataagent config --quiet

# 1. 构建商城和后台。依赖已安装且依赖声明、锁文件未变时可跳过 install。
pnpm --dir frontend install --frozen-lockfile
pnpm --dir frontend build

# 2. 清理旧打包产物，将最新页面和后端一起打入 JAR。
.\backend\mvnw.cmd -f backend/pom.xml clean package -DskipTests

# 3. 只重建并更新 app，等待健康检查通过。
docker compose -p commerce-dataagent up -d --build --no-deps --wait app

# 4. 使用实际映射的端口验证健康接口、商城、后台和商品目录。
docker compose -p commerce-dataagent ps
$baseUrl = 'http://' + (docker compose -p commerce-dataagent port app 8080)
Invoke-RestMethod "$baseUrl/api/health"
(Invoke-WebRequest "$baseUrl/shop/index.html").StatusCode
(Invoke-WebRequest "$baseUrl/admin/").StatusCode
(Invoke-WebRequest "$baseUrl/api/public/catalog/products?limit=1").StatusCode
(Invoke-WebRequest "$baseUrl/api/public/catalog/weekly-recommendations").StatusCode
```

`clean` 只清理 Maven 构建目录。示例假定相关测试已通过，`-DskipTests` 会跳过测试，需要同时运行后端测试时去掉该参数。任一步失败都应先排查，避免用旧产物继续部署。

更新期间 `app` 会短暂中断。原数据库、商品图片和日志卷继续使用，无需执行 `Initialize` 或重新导入种子。**不要执行 `docker compose down -v`**，该命令会删除命名卷。

#### 按改动范围选择步骤

| 改动 | 操作 |
| --- | --- |
| 只改前端，或前后端一起改 | 执行第 1–4 步 |
| 只改 Java 或后端资源 | 确认 `frontend/shop/dist` 和 `frontend/admin/dist` 都是当前版本后，执行第 2–4 步。缺少任一目录或版本不确定时从第 1 步开始 |
| 只改 `.env` 中传给 `app` 的运行配置 | 执行 `docker compose -p commerce-dataagent up -d --no-deps --wait app`，再执行第 4 步。`restart` 不会重新读取环境变量 |
| 只改已启用的 Python 评测 Worker | 执行 `docker compose -p commerce-dataagent --profile evaluation-worker up -d --build --wait evaluation-worker`，按[评测 Worker 说明](#启用可选-ragas-worker-与评测)检查健康状态 |

确认 `app` 和 `postgres` 均为 `healthy`，商城、后台入口均返回 200，再打开实际修改的页面验证。若页面仍显示旧样式，先按 `Ctrl+F5` 强制刷新，再确认前端构建、JAR 打包和镜像构建的顺序。若应用未通过健康检查，查看 `docker compose -p commerce-dataagent logs --tail 50 app` 和下方排障说明。

### 包含数据库迁移的升级

**旧库从 V020 升级到 V022 时**，按[商品图片模型维护窗口切换](docs/postgresql-deployment.md#商品图片模型维护窗口切换v021--v022)操作，跳过下方通用的 `Initialize` 步骤。先配对备份数据库与图片并预检，执行 V021 后停写核对主图、图库和原图片地址，验证通过才执行 V022 删除旧表和旧列。若健康检查通过，但商品列表和本周推荐返回 500，且 PostgreSQL 日志出现 `column p.primary_asset_id does not exist`，请先检查 V021 是否仍待执行。

应用启动时不会自动迁移数据库。若有新增 Flyway 脚本，按以下顺序升级，备份与回退命令见[部署指南第 10 节](docs/commerce-dataagent-deploy-guide.md#10-后续更新的固定流程)。

1. 完成上文第 1、2 步，先不要更新运行中的容器。
2. 暂停外部写入，停止正在运行的 Worker 和 `app`，保持 PostgreSQL 健康运行。将**数据库与商品图片配套备份**，保留旧镜像。
3. 若版本新增演示图片，按[图片部署说明](docs/product-media.md)补入原媒体卷并核对摘要。重建镜像不会覆盖已有媒体卷。
4. 按[首次启动](#首次从空库启动)中的说明设置迁移密码，先演练 `Initialize`，核对目标后再加 `-Apply` 执行增量迁移。迁移失败时停止升级。
5. 迁移成功后执行上文第 3、4 步，再启动原先启用的 Worker。若数据库变更与旧版本不兼容，回退时需同时恢复匹配的数据库和图片备份。

历史部署与数据保留核验见[商城改造与部署验收](docs/superpowers/reports/2026-12-25-storefront-compact-ui-acceptance.md)。

### 启动一直 Waiting 或 unhealthy

`up --wait` 会等待 `/api/health` 返回成功。若 app 已运行但持续返回 503，先检查健康响应和 PG 错误，不能仅延长等待时间：

```powershell
docker compose -p commerce-dataagent ps -a
docker compose -p commerce-dataagent exec app curl -sS http://localhost:8080/api/health
docker compose -p commerce-dataagent logs --tail 20 postgres
```

如果日志出现 `analytics_active_release`、`knowledge_builds` 或 `evaluation_runs` 不存在，说明当前连接的库未完成结构初始化或迁移。创建 PG 容器只准备数据库、角色与 schema，不会自动创建业务表；即使 PG 显示 healthy，也必须执行首次 `Initialize`。先核对项目和数据卷，确认使用这套新环境后执行：

```powershell
docker compose -p commerce-dataagent stop app
# 若 Worker 正在运行，也先停止它；确保当前终端使用上文配置的 JDK 21。
$env:COMMERCE_PG_MIGRATION_PASSWORD = Read-Host '输入与 .env 一致的迁移密码' -MaskInput
.\scripts\postgres-environment.ps1 -ProjectName commerce-dataagent -Action Initialize
.\scripts\postgres-environment.ps1 -ProjectName commerce-dataagent -Action Initialize -Apply
docker compose -p commerce-dataagent up -d --wait app
Invoke-RestMethod http://127.0.0.1:8080/api/health # 自定义端口时同步修改
```

若本应存在旧数据却连到了空库，先核对 Compose 项目名、卷及备份，不把新种子初始化当作恢复旧数据。当前演示图片种子使用 `V020__demo_product_photos.sql`，与结构迁移共用同一 Flyway 版本序列；旧文件名 `V015__demo_product_photos.sql` 会与购物车迁移重号，必须使用修正后的源码，不能通过关闭版本校验或 `repair` 跳过。

### 启用真实 Embedding 与经营问数

在 `.env` 配置以下项目后重建/更新 app 容器：

| 配置 | 含义 |
| --- | --- |
| `COMMERCE_CHAT_ENDPOINT` / `API_KEY` / `MODEL` | OpenAI 兼容生成模型的服务基础地址、密钥和模型 |
| `COMMERCE_EMBEDDING_ENDPOINT` / `API_KEY` / `MODEL` | Embedding 的**完整接口地址**、密钥和模型 |
| `COMMERCE_EMBEDDING_DIMENSIONS` | 模型实际输出维度，默认 1536，不会自动推断 |
| `COMMERCE_SQL_ENABLED=true` | 显式开放独立 `commerce_query` 受限执行通道 |

表中缩写的 `API_KEY`、`MODEL` 分别使用对应 `COMMERCE_CHAT_` 或 `COMMERCE_EMBEDDING_` 前缀，完整名称见 [.env.example](.env.example)。Docker 内的 `localhost` 指容器自身；在 Docker Desktop 访问宿主 Ollama 时，可使用 `http://host.docker.internal:11434/v1/embeddings`。该适配器要求非空 API Key，本地兼容服务若不校验密钥可填写非秘密占位值。宿主服务仍需实际允许容器访问，不能只验证宿主请求成功。

非内置维度须先显式准备向量表。例如模型输出 **1024 维**，并将 `.env` 的维度同步设为 1024：

```powershell
# 这里是宿主访问PG的地址，端口须与 .env 的 COMMERCE_PG_PORT 一致。
$env:COMMERCE_PG_URL = 'jdbc:postgresql://127.0.0.1:5433/commerce'
.\scripts\prepare-pgvector-space.ps1 -Database commerce -Dimensions 1024 -Container commerce-dataagent-postgres-1
.\scripts\prepare-pgvector-space.ps1 -Database commerce -Dimensions 1024 -Container commerce-dataagent-postgres-1 -Apply
docker compose -p commerce-dataagent up -d --build --wait app
```

管理员在「知识与规则」构建业务知识候选并验证、激活，结构目录索引按 [Agent PG 查询协议](docs/postgresql-agent-sql.md) 和 [pgvector 与知识发布](docs/postgresql-vector-publication.md) 准备。模型/维度/端点变化后重新构建匹配空间，不能只改配置继续使用旧索引。业务及事务口径见 [业务 SQL 与事务](docs/postgresql-business-sql.md)。

### 启用可选 Ragas Worker 与评测

在 `.env` 将 `COMMERCE_EVAL_WORKER_ENABLED=true`，设置非空的 `COMMERCE_EVAL_WORKER_TOKEN`，并配置 `COMMERCE_EVAL_JUDGE_CONFIG_ID`、`PROVIDER`、`MODEL`、`BASE_URL`、`API_KEY`。这些 Judge 变量统一带 `COMMERCE_EVAL_JUDGE_` 前缀；Java 与 Worker 的配置 ID、provider 和 model 必须一致，Worker 令牌不能用模型 API Key 代替。

```powershell
docker compose -p commerce-dataagent --profile evaluation-worker up -d --build --wait evaluation-worker app
docker compose -p commerce-dataagent exec evaluation-worker python -c "import urllib.request; print(urllib.request.urlopen('http://127.0.0.1:18229/health').status)"
```

Compose profile 负责启动 Worker，`COMMERCE_EVAL_WORKER_ENABLED` 负责应用是否启用它，**两者都需设置**。Worker 健康不等于 Judge 评分成功；启用 Worker 也不会自动创建评测基线。先按 [隔离评测运行](docs/agent-evaluation-runtime.md) 准备并封存独立 `commerce_eval_*` 数据库、服务端基线与索引，再审核发布评测集、创建任务；Judge 和协议约束见 [评分配置](docs/agent-evaluation-scoring.md)。不配置基线时没有可选评测来源。

### 启用可选 Langfuse

默认保持 `COMMERCE_OBSERVABILITY_LANGFUSE_ENABLED=false`；本地日志与数据库审计仍工作。需要调试时，Java 设置该开关及对应 `ENDPOINT`、`PUBLIC_KEY`、`SECRET_KEY`，Worker 设置独立的 `COMMERCE_OBSERVABILITY_WORKER_LANGFUSE_*` 配置；两端指向同一受控项目。端点须填写接收端实际支持的完整 OTLP traces 路径，不能只填写管理页面地址。

当前仅完成受控元数据导出和本地协议测试，**真实 Langfuse 的鉴权、属性接收及 30 天/7 天删除尚未验收**。正文采集在代码中保持 `BODY_EXPORT_NOT_READY`，不能仅通过环境开关开启。保留与兼容边界见 [Agent 执行观测说明](docs/agent-observability.md)，当前验收结果见 [A01–A11 记录](docs/superpowers/reports/2026-12-24-agent-observability-acceptance.md)。本仓库不会自动部署或借用其他项目的 Langfuse。

### 日志与停止

默认部署将日志写入独立 `log-data` 卷；Java 为 `/var/lib/commerce/logs/commerce-dataagent.jsonl`，Worker 为同目录的 `commerce-evaluation-worker.jsonl`。默认每服务 14 天且最多 1GiB，活动文件 20MiB，临时 DEBUG 租约最多 24 小时。控制台主要保留告警摘要，`docker compose logs` 不代表全部执行记录。

```powershell
docker compose -p commerce-dataagent logs --tail 50 app
docker compose -p commerce-dataagent exec app tail -n 50 /var/lib/commerce/logs/commerce-dataagent.jsonl
```

普通重启使用 `docker compose -p commerce-dataagent restart app`。停止默认服务用 `docker compose -p commerce-dataagent stop app postgres`，Worker 若已启动先停止它。停止服务保留三个卷。代码或配置有变化时，请按[重新打包部署](#修改代码后重新打包部署)更新容器。

数据库运维脚本默认 dry-run，核对目标后才加 `-Apply`；备份、空库恢复与精确重置见 [部署与恢复](docs/postgresql-deployment.md)，配套图片恢复见 [图片说明](docs/product-media.md)及 `scripts/storefront-media-backup.py`。单独 PG dump 不包含图片、日志或其他评测数据库，固定基线须逐库备份。

## 本地演示

后台登录后选择「经营看板」，可按日期、商品和成交品类查询实付金额、支付订单数、销量及退款金额，查看趋势、排行、同期比较及授权明细；页面展示实际时间范围和规则版本。

管理员在「知识与规则」维护指标释义、业务别名、问法库、数据库字段口径和指标规则，支持试算、候选构建及显式整体激活。候选达到 `INDEXED` 后仍须验证；旧版本供在途轮次使用。

### 后台模块地址与页面现场

`/admin/` 登录后默认进入订单履约，也支持直接定位模块：

- [订单履约](http://localhost:8080/admin/#/fulfillment)：`/admin/#/fulfillment`。
- [商品与库存](http://localhost:8080/admin/#/business)：`/admin/#/business`，运营和管理员可用。
- [经营看板](http://localhost:8080/admin/#/analytics?period=THIS_WEEK)：`/admin/#/analytics?period=THIS_WEEK` 表示本周截至当前；`RECENT_7_DAYS` 表示最近七天。
- [知识与规则](http://localhost:8080/admin/#/knowledge)：`/admin/#/knowledge`，仅管理员可用。
- [评测中心](http://localhost:8080/admin/#/evaluation)：`/admin/#/evaluation`，仅管理员可用，运行前需配置基线和相关依赖。

看板成功查询后，地址记录已应用筛选。例如 `/admin/#/analytics?startDate=2026-12-01&endDate=2026-12-12&categoryId=1&compare=true` 表示指定日期、品类与上周同期比较。只编辑筛选或查询失败不会提交新地址；浏览器前进、后退会恢复对应模块与筛选。非法模块或筛选会回退并提示，运营打开知识地址会回到履约，地址不能绕过权限检查。

同一登录会话内切换模块会保留履约选中订单、未提交运单、看板筛选与明细页码，以及知识表单输入；返回页面不会自动保存或重复提交操作。刷新页面则只从地址恢复模块与看板筛选，重新读取服务端数据，未提交表单和原结果不会跨刷新保留。相对区间会重新计算截至时刻，新结果展示本次的实际范围、规则版本和查询时间。

退出成功、会话失效或重新核对到不同身份后，页面现场会清理；退出失败保留当前现场。后台重新获得焦点或回到可见状态时会核对身份。知识候选状态仅在该模块可见时轮询，返回时更新状态并保留编辑输入。

构建候选前，将根目录 `.env.example` 复制为 `.env`，填写 `COMMERCE_EMBEDDING_ENDPOINT`（完整的 OpenAI 兼容 embeddings 接口地址）、`COMMERCE_EMBEDDING_API_KEY`、`COMMERCE_EMBEDDING_MODEL` 和匹配模型的 `COMMERCE_EMBEDDING_DIMENSIONS`。启动后配置生效。缺少配置会使构建明确失败，商城与当前看板仍可使用。模型和维度随候选冻结，变更后应创建新候选。

### 商城页面样式与交互

商城采用全宽布局：桌面两侧保留约 32px 留白，商品卡片按可用宽度排列，不拉伸成大块信息栏；手机采用紧凑双列。保留商品搜索、分类、分页和本周推荐。

- **商品预览**：桌面卡片宽约 180px，上方为小图，下方仅商品名称、价格及价格右侧的「＋」。详细描述、规格、编码和库存不常驻卡片；游客看到相同的简要预览。
- **查看详情**：点击商品图片、名称或下方信息区打开详情弹窗，查看完整图片、描述及真实 SKU 的价格、规格和可售状态。游客从详情进入登录后购买。
- **规格加购**：登录后点击「＋」先打开规格弹窗，选择可售规格后点击「确认添加 1 件」才写入购物车。仅一种规格时也先确认；取消不增加数量，售罄规格不可选。成功后关闭弹窗并更新顶部购物车总件数，不弹出“已添加数量”提示，也不自动打开购物车；失败在弹窗内显示原业务错误。
- **独立购物车与结算**：右上角按钮打开购物车抽屉，保留勾选、数量调整、移除及失效/变价提示；点击「去结算」进入独立结算弹窗，继续使用现有地址、价格确认、结算预览和幂等提交流程。
- **个人信息按需查看**：首页仅保留订单、收货地址和账户设置入口，点击后打开对应弹窗。提交订单后自动进入订单窗口，保留模拟支付、关单、收货和整单退款；地址维护、昵称及密码修改功能继续可用。

详情与个人信息弹窗支持关闭按钮、Esc 和遮罩关闭；正在提交时禁止关闭。截图：[正式商城桌面](docs/screenshots/storefront-compact-desktop.png)、[规格选择](docs/screenshots/storefront-spec-picker.png)、[手机布局](docs/screenshots/storefront-compact-mobile.png)。本次改造的相关验证为前端构建、7 项客户端单测及 16 项真实浏览器用例通过，交易验收在隔离测试库执行，详见[验收记录](docs/superpowers/reports/2026-12-25-storefront-compact-ui-acceptance.md)。

### 顾客自助注册与地址簿

商城登录卡片提供「注册顾客账号」，注册只创建顾客账号并引导登录。登录后可在「账号资料」维护昵称、验证原密码后修改密码（成功后全部既有会话失效并要求重新登录），并在「收货地址」维护本人地址、设置默认地址；结算表单在未填写时自动使用默认地址。接口、校验与会话契约见 [顾客账号、会话与地址簿接口说明](docs/storefront-account-api.md)。

### 购物车

登录顾客在商城加入或调整的商品持久保存在本人购物车，按 `(账号, SKU)` 唯一，刷新和重新登录后恢复；下架、售罄和变价条目会明确标注，过期修订拒绝覆盖。规则见 [购物车接口与持久化规则](docs/storefront-cart-api.md)。结算前生成 10 分钟限时预览，显式确认变价后用幂等键提交，保证重复点击与响应丢失只创建一笔订单，详见 [结算预览与幂等提交协议](docs/storefront-checkout-api.md)。

### 商品目录

商城搜索与分类导航读取真实公开目录 `/api/public/catalog`，商品卡片使用后台维护的主图，详情可切换规格并查看当前售价与可售状态；全站免运费，未发货订单可申请整单退款。后台「商品与库存」支持商品、SKU 与库存的有界分页检索及按自然日筛选流水。接口与规则见 [商品目录与后台查询接口](docs/storefront-catalog-api.md)。

### 商品图片管理

后台「商品与库存」可按商品上传本地图片，选择主图、调整顺序并显式保存关联；上传成功但尚未保存的图片保持「待关联」，不会向游客公开。管理员可清理未引用图片，替换图片只解绑旧资产、不覆盖旧文件。上传协议、角色边界、清理与备份要求见 [商品图片说明](docs/product-media.md)。

### 测试账号

- 顾客：`customer-a`、`customer-b`，登录[商城](http://localhost:8080/)，可购买商品、查看自己的订单及申请退款。
- 运营：`operator-a`、`operator-b`，登录[管理后台](http://localhost:8080/admin/)，可处理订单履约、退款审核及查看经营看板。
- 管理员：`admin`，登录管理后台，除运营功能外，还可维护知识与指标规则、构建候选索引。

以上账号的统一密码为 **`CommerceDemo123!`**。

账号与种子由独立迁移入口显式初始化，普通应用启动不会写入种子或创建结构。Docker Compose 默认启用 demo；IDEA 启动也需先初始化对应数据库。这些账号仅用于本地演示和测试。

用 `customer-a` 登录后可读取 `/api/customer/orders/DEMO-ORDER-A`。不同角色可通过各自授权的访问接口验证权限。

## 验证

交易与库存补齐增加了商品、SKU、库存调整及流水入口 `/admin/#/business`，运营与管理员可用。下单预占、支付扣减、关单释放及退款回补在同一业务事务中记录流水；模拟失败会保留尝试记录，重试须显式使用新幂等键。新表和新增字段均有简短中文 COMMENT。

Agent 由 ChatAgent 统一入口委派 SqlAgent，查询使用独立 commerce_query、PG授权目录与视图。角色由受控PG引导准备，显式设置 COMMERCE_SQL_ENABLED=true；不再使用旧 MySQL 授权模板。模型和索引未就绪时明确提示，不能使用业务写账号代替只读账号。

```powershell
pnpm --dir frontend test
.\backend\mvnw.cmd -f backend/pom.xml test
python -m unittest discover -s scripts/evaluation -p 'test_*.py'
python -m unittest discover -s scripts -p test_postgres_lifecycle.py
```

真实PG工程冒烟必须使用独立 commerce-*-test 项目和端口。构建后按上述顺序启动PG、Initialize、再启动app；app启动时追加 `-f compose.yaml -f compose.smoke.yaml`，显式使用测试profile、test-agent-v1生成模型身份和64维test-hash-v1空间，并清空远程模型凭据。64维确定性模型仅用于工程验证。

```powershell
.\tests\compose-smoke.ps1 -ProjectName commerce-pg-smoke-test
.\tests\trade-smoke.ps1 -ProjectName commerce-pg-smoke-test
.\tests\analytics-smoke.ps1 -ProjectName commerce-pg-smoke-test
.\tests\knowledge-smoke.ps1 -ProjectName commerce-pg-smoke-test
$env:COMMERCE_TEST_URL='http://127.0.0.1:18096' # 改为该隔离app实际端口
$env:COMMERCE_TEST_PROJECT='commerce-pg-smoke-test'
pnpm --dir frontend exec playwright test --config playwright.pg-smoke.config.cjs
```

`agent-evaluation-smoke.ps1` 还需要按 [隔离运行说明](docs/agent-evaluation-runtime.md) 配置独立评测数据库、固定核心账本及服务端基线，再传入 BaselineId、ManifestHash。它验证知识发布、SQL_ONLY零执行、仅结果隐藏SQL、评测标准发布和两种模式；原100题不自动解除复核。

```powershell
.\tests\agent-evaluation-smoke.ps1 -ProjectName commerce-pg-smoke-test -BaselineId pg-smoke -ManifestHash '<固定账本清单sha256>'
```

[第6组验收](docs/superpowers/reports/2026-12-20-postgresql-group-6-acceptance.md) 区分真实PG/打包应用、模型替身、N/A/INCOMPLETE与实际质量。旧METRIC模式的agent/release浏览器专项保留场景，已转换PG夹具，未纳入本组当前统一Agent页面通过数；当前输出契约由HTTP冒烟验证。拦截API的页面现场回归使用 `playwright.workspace.config.cjs`，其结果不能代替真实后端测试。

### 对话与输出选项

经营问数由一个会话入口处理聊天、口径解释、查数和 SQL 生成。输入框下“仅生成 SQL”“仅返回查询结果”为互斥单选，初始均未选；“恢复默认”解除选择。未选时按本轮文字要求决定，普通查数默认 SQL 和结果一起返回，明确生成 SQL 默认只生成；界面选择优先于文字。只生成仍须校验并标记“未执行”，仅结果在历史和重试也隐藏 SQL/参数。闲聊不触发数据库查询。

### 迁移终验状态

第7组工程终验（7.2）已通过；本机Ollama已于12月21日修复并完成真实链路实测；本批5/6应查询题正确，Ragas存在1条ERROR，质量INCOMPLETE；用户已确认7.1按真实链路执行与结果记录完成（22/22），质量问题仍保留。12月21日已对实际Agent解释取得Ragas均分0.5278（6有效/1 ERROR/5 N/A），见[真实实测记录](docs/superpowers/reports/2026-12-21-postgresql-7.1-real-acceptance.md)。12月20日独立校准样本1.0/0.0/0.0仍保留，详见[第7组记录](docs/superpowers/reports/2026-12-20-postgresql-group-7-acceptance.md)。`scripts/agent-live-acceptance.ps1`现在只运行已审核发布的评测集，拒绝确定性测试profile并原样保存实际报告，不再使用旧MySQL/Milvus或固定PASS结论。

### Agent 执行观测（默认关闭外发）

Java/Worker 已有单行安全 JSON 运行日志及本地 `requestId/traceId/spanId` 关联，11 个 Graph 节点、模型、检索、Tool 和修复循环均有元数据记录，Java 到 Worker 使用 `traceparent` 关联。外发默认关闭，完整部署配置见上文。当前任务为 **17/20**：5.2、5.3、6.3 未完成，受控 OTLP 客户端的本地协议测试不等于真实 Langfuse 互通与删除通过，正文仍禁止开启。实现与未验证边界见 [观测说明](docs/agent-observability.md)及 [A01–A11 验收记录](docs/superpowers/reports/2026-12-24-agent-observability-acceptance.md)。
