# commerce-dataagent 本机 Docker 部署操作手册

适用范围：Windows、PowerShell 7、Docker Desktop；以 `D:/git project/CommerceDataAgent` 当前工作区源码构建。本文提供操作方法，未实际启动新部署或修改现有数据。首次部署创建独立业务环境；后续更新复用同一项目和数据卷。

## 部署结果与构建关系

| 项目 | 约定 |
|---|---|
| Compose 项目 | `commerce-dataagent`，每次命令都显式指定 |
| 应用容器 | `commerce-dataagent-app-1` |
| 数据库容器 | `commerce-dataagent-postgres-1` |
| 商城 / 后台 | `http://localhost:8080/shop/` / `http://localhost:8080/admin/` |
| 主业务库 | `commerce`，本机端口 `5433` |
| 数据 / 图片 / 日志卷 | `commerce-dataagent_postgres-data` / `commerce-dataagent_media-data` / `commerce-dataagent_log-data` |
| 可选服务 | 评测 Worker、Langfuse 默认不启用 |

构建顺序为：前端源码 → 两端 dist → Maven 打包为一个 Spring Boot JAR → Dockerfile 复制 JAR 和演示图片 → Compose 启动应用。前后端由同一个应用提供，无需单独启动 Nginx 或前端开发服务器。

原有 `commerce-pg-real-test` 使用应用端口 18100、数据库端口 15469，属于独立评测环境。本文不复用其 `commerce_eval_real` 库，也不改名或删除其数据卷。切换 Compose 项目名会改变默认卷名，不会自动搬迁旧数据。

## 1. 固定目录和工具版本

在 PowerShell 7 中执行，后文命令沿用同一个终端：

```powershell
Set-Location 'D:/git project/CommerceDataAgent'
$ErrorActionPreference = 'Stop'
$env:JAVA_HOME = "$HOME/.jdks/jdk-21.0.13.1+2"
$env:PATH = "$env:JAVA_HOME/bin;$env:PATH"

# PowerShell 的 ErrorActionPreference 不保证原生命令非零退出即停止。
# 本手册通过这个辅助函数阻止失败后继续执行。
function Invoke-DeployCommand {
    param([scriptblock]$Command)
    & $Command
    if ($LASTEXITCODE -ne 0) {
        throw "命令失败，停止部署：$Command"
    }
}

Invoke-DeployCommand { java -version }
Invoke-DeployCommand { .\backend\mvnw.cmd -version }
Invoke-DeployCommand { node --version }
Invoke-DeployCommand { docker info --format '{{.OSType}}' }
Invoke-DeployCommand { docker compose version }
git status --short
```

核对 Java 与 Maven 都使用 JDK 21，Docker 输出 `linux`。本机已有上述 JDK 目录；更换机器时修改路径。当前本机 Node 为 24，前端包声明 `pnpm@10.32.1`，后续通过 Corepack 在前端目录选择该版本。

原因：Maven 在宿主机编译，容器中有 Java 21 并不能弥补宿主机仍使用 Java 8。构建使用的是当前工作区，未提交修改也会进入产物；记录状态可追溯实际部署内容，不要为部署盲目 pull 或清除修改。

## 2. 首次核对 Docker 构建上下文

当前 Dockerfile 有 `COPY demo/media/ /var/lib/commerce/media/`，但核查时 `.dockerignore` 只放行 JAR。首次构建前，将 `.dockerignore` 调整为以下内容，之后保留该修正：

```dockerignore
**
!backend/
!backend/target/
!backend/target/commerce-dataagent-0.1.0-SNAPSHOT.jar
!demo/
!demo/media/
!demo/media/**
```

原因：被忽略的文件不会进入 Docker 构建上下文，COPY 会失败。逐级放行父目录和图片文件，仍保持构建上下文很小。本文仅记录修正方法，未替你改写该文件；如之后 Dockerfile 增加其他 COPY，同步核对放行项。

## 3. 配置 .env

首次没有 `.env` 时才复制，已有文件继续编辑，保留真实模型凭据：

```powershell
if (!(Test-Path -LiteralPath .env)) {
    Copy-Item -LiteralPath .env.example -Destination .env
}
```

在 `.env` 中核对以下配置。每个键只保留一个有效定义；示例密码仅用于本机开发。真实模型密钥填写在已有对应字段，不要贴入共享文档或提交 Git。

```dotenv
COMMERCE_PORT=8080
COMMERCE_PROFILE=demo
COMMERCE_PG_PORT=5433
COMMERCE_PG_URL=jdbc:postgresql://127.0.0.1:5433/commerce

COMMERCE_PG_BOOTSTRAP_PASSWORD=commerce-bootstrap-local
COMMERCE_PG_MIGRATION_PASSWORD=commerce-migration-local
COMMERCE_DB_PASSWORD=commerce-app-local
COMMERCE_QUERY_PASSWORD=commerce-query-local

COMMERCE_SQL_ENABLED=true
COMMERCE_EMBEDDING_ENDPOINT=http://host.docker.internal:11434/v1/embeddings
COMMERCE_EMBEDDING_MODEL=qwen3-embedding:0.6b
COMMERCE_EMBEDDING_DIMENSIONS=1024
COMMERCE_CHAT_ENDPOINT=https://api.deepseek.com
COMMERCE_CHAT_MODEL=deepseek-flash
COMMERCE_CHAT_API_KEY=填写已有真实密钥
COMMERCE_EVAL_WORKER_ENABLED=false
COMMERCE_OBSERVABILITY_LANGFUSE_ENABLED=false
```

其他角色密码沿用 `.env.example` 中的配置，或在首次建库前统一设定。Embedding 的鉴权字段按实际服务配置；本机无鉴权 Ollama 可留空。

原因与约束：

- `demo` 是本项目正常演示配置；不叠加测试 profile、`compose.smoke.yaml` 或旧评测覆盖文件。
- 宿主机访问 PG 使用 `127.0.0.1:5433`；应用容器访问 PG 使用 Compose 服务地址 `postgres:5432`。Compose 已为应用固定后者。
- 应用容器中的 `127.0.0.1` 指向应用容器自身；访问宿主机 Ollama 使用 `host.docker.internal`。Ollama 必须已经运行、装有对应模型，且可从 Docker 网络访问。
- 1024 维必须与真实模型输出及向量表一致；后续第 7 步准备此维度表。
- SQL 问数通过独立只读账号运行。只部署商城时，可设 `COMMERCE_SQL_ENABLED=false`，模型配置也可暂缺。
- 评测 Worker 和 Langfuse 是按需服务，不是商城启动前置依赖。
- `.env` 供 Compose 读取，不会自动导入 PowerShell；同名进程环境变量还可能覆盖 `.env`。部署前检查当前终端是否遗留旧的 `COMMERCE_*` 配置，不要打印密钥。
- 已有卷不会重新执行首次引导 SQL；修改 `.env` 密码不会自动修改库内角色密码。

只验证配置，不输出包含真实密钥的完整解析结果：

```powershell
Invoke-DeployCommand { docker compose -p commerce-dataagent config --quiet }
```

## 4. 构建前端

```powershell
Push-Location frontend
try {
    Invoke-DeployCommand { corepack pnpm --version }
    Invoke-DeployCommand { corepack pnpm install --frozen-lockfile }
    Invoke-DeployCommand { corepack pnpm build }
} finally {
    Pop-Location
}

if (!(Test-Path frontend/shop/dist/index.html) -or
    !(Test-Path frontend/admin/dist/index.html)) {
    throw '商城或后台前端构建产物缺失。'
}
```

原因：Corepack 使用 `frontend/package.json` 指定的包管理器；锁文件固定依赖解析。构建脚本依次构建商城和后台，Maven 随后将两端静态资源收进 JAR。只改前端也必须重新打 JAR。

## 5. 测试并打包后端

```powershell
Invoke-DeployCommand { .\backend\mvnw.cmd -f backend/pom.xml clean verify }
if (!(Test-Path backend/target/commerce-dataagent-0.1.0-SNAPSHOT.jar)) {
    throw '应用 JAR 缺失。'
}
```

原因：`clean` 清除旧 target，避免残留静态资源；`verify` 执行默认测试和打包。需要专用数据库开关的集成测试可能跳过，不能把此次成功视为全部真实模型/集成验收。若同一份源码已完成相应验证，可使用 `clean package -DskipTests` 只重建产物，不必重复已通过测试。

## 6. 创建数据库容器，显式执行迁移

```powershell
# 必须与该实例首次引导时使用的迁移密码一致；自定义时替换此值。
$env:COMMERCE_PG_MIGRATION_PASSWORD = 'commerce-migration-local'
Invoke-DeployCommand { docker compose -p commerce-dataagent up -d --wait postgres }

# 首次部署通常没有 app；更新已有环境时先完成后文备份。
Invoke-DeployCommand { docker compose -p commerce-dataagent stop app }
.\scripts\postgres-environment.ps1 -ProjectName commerce-dataagent -Action Initialize
.\scripts\postgres-environment.ps1 -ProjectName commerce-dataagent -Action Initialize -Apply
```

原因：首次空卷启动 PG 会运行 `001-bootstrap.sql`，创建角色、schema、扩展；容器健康表示 PG/扩展就绪，不代表业务表已完成。Initialize 默认仅演练，`-Apply` 才以 `commerce_migrator` 执行 Flyway 增量迁移和受版本管理的种子。应用运行账号 `commerce_app` 没有建表权限，应用启动也默认不迁移。

迁移失败立即停止，不执行 clean、repair 或清卷来绕过错误。已有数据库更新前必须备份。Flyway 再执行只应用尚未执行的版本，不会每次重置业务数据。

## 7. 准备当前模型的 1024 维向量表

```powershell
$env:COMMERCE_PG_URL = 'jdbc:postgresql://127.0.0.1:5433/commerce'
.\scripts\prepare-pgvector-space.ps1 -Database commerce -Dimensions 1024 `
    -Container commerce-dataagent-postgres-1
.\scripts\prepare-pgvector-space.ps1 -Database commerce -Dimensions 1024 `
    -Container commerce-dataagent-postgres-1 -Apply
```

原因：基础迁移准备的是 64/1536 维表，当前模型用 1024 维，需要显式准备。指定容器后使用容器内 psql，无需宿主机另装客户端；脚本校验 JDBC 地址、映射端口及容器归属。此操作准备存储，不会自动生成知识向量或发布知识。更改 PG 端口时，同时修改这里的 JDBC URL。

## 8. 构建应用镜像并启动

```powershell
Invoke-DeployCommand { docker compose -p commerce-dataagent build app }
Invoke-DeployCommand { docker compose -p commerce-dataagent up -d --wait app }
Invoke-DeployCommand { docker compose -p commerce-dataagent ps }
Invoke-RestMethod 'http://127.0.0.1:8080/api/health'
```

原因：`build app` 将第 5 步的新 JAR 打入镜像；`up` 按镜像和配置创建/重建容器。`restart` 只重启旧容器，不能代替部署新镜像或应用新的环境变量。Dockerfile 不编译源码，因此只执行 `up --build` 可能部署旧 JAR。

当前 Compose 会挂载数据库、图片和日志三个独立卷。全新图片卷会从镜像目录复制初始图片；已有图片卷会覆盖镜像目录视图，重新构建不会自动补齐其中缺失的演示图片。既有卷补图应按 `docs/product-media.md` 的演练/Apply 流程处理，保留用户上传文件。

## 9. 验收商城与 Agent

打开商城 `http://localhost:8080/shop/` 和后台 `http://localhost:8080/admin/`，验证登录、商品列表及图片、购物车、订单/后台查询等本次涉及的主要功能。

首次库还需在后台「知识与规则」提交候选构建，等待 `INDEXED`，完成代表性检索/试问及规则核对后再激活。准备向量表、模型配置完整与知识发布完成是不同步骤；模型/端点或维度变化后也需要按新配置重建、校验并激活。

`/api/health` 的数据库、pgvector、knowledge、embedding、worker 分别报告状态。知识未发布不代表商城不可用；`worker=DISABLED` 是日常配置，`CONFIGURED` 也只表示配置启用，不证明远程评分服务可达。容器 healthy 或 HTTP 200 不能代替实际模型调用及业务验收。

失败时先读取本项目最近日志：

```powershell
docker compose -p commerce-dataagent logs --tail 100 app
docker compose -p commerce-dataagent logs --tail 50 postgres
```

若 Agent 请求超时，分别检查容器到宿主机 Ollama 的连接与容器到生成模型端点的出站网络。旧评测容器曾使用宿主机代理，新部署默认不继承；仅在实际需要时配置该环境，不复制旧评测库、账号和运行参数。

## 10. 后续更新的固定流程

每次继续使用同一目录、项目名、端口和卷。先执行第 1 步工具/源码检查、核对第 3 步配置，再完成第 4–5 步构建，缩短停机时间。随后按以下顺序备份、迁移、换应用：

```powershell
# 阻止新写入；还应暂停外部写入者及评测任务提交。
Invoke-DeployCommand { docker compose -p commerce-dataagent stop app }

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$backupDirectory = Join-Path (Get-Location) ".superpowers/deploy-backup-$stamp"
New-Item -ItemType Directory -Path $backupDirectory | Out-Null
New-Item -ItemType Directory -Path (Join-Path $backupDirectory 'media') | Out-Null

# 数据库元数据与实际图片必须配对保存；停止的容器也可以 docker cp。
.\scripts\postgres-environment.ps1 -ProjectName commerce-dataagent -Action Backup `
    -BackupFile (Join-Path $backupDirectory 'commerce.dump') -Apply
$mediaDestination = Join-Path $backupDirectory 'media'
Invoke-DeployCommand { docker cp 'commerce-dataagent-app-1:/var/lib/commerce/media/.' $mediaDestination }

# 保留旧镜像，不将回退仅寄托于源码重新构建。
$appInfo = @(docker inspect commerce-dataagent-app-1 | ConvertFrom-Json)[0]
if ($LASTEXITCODE -ne 0 -or !$appInfo.Image) { throw '读取旧应用镜像失败。' }
$previousImage = $appInfo.Image
$rollbackTag = "commerce-dataagent-app:before-$stamp"
Invoke-DeployCommand { docker image tag $previousImage $rollbackTag }
Invoke-DeployCommand { docker image save -o (Join-Path $backupDirectory 'app-image.tar') $rollbackTag }

# 迁移密码仍须与数据库一致。
.\scripts\postgres-environment.ps1 -ProjectName commerce-dataagent -Action Initialize
.\scripts\postgres-environment.ps1 -ProjectName commerce-dataagent -Action Initialize -Apply

# 模型维度新增/变化时，按第7步准备对应表，再重建知识。
Invoke-DeployCommand { docker compose -p commerce-dataagent build app }
Invoke-DeployCommand { docker compose -p commerce-dataagent up -d --wait app }
Invoke-RestMethod 'http://127.0.0.1:8080/api/health'
```

原因：数据库迁移可能使旧应用不再兼容，所以备份必须发生在迁移之前，且同时保留数据库、图片和旧镜像；配置及凭据另行安全保管，不提交到仓库。上述数据库备份只包含主库，另有评测基线数据库时须逐库备份。

如果没有数据库变更，重新运行 Initialize 通常只做版本/校验和验证。只修改运行配置时无需重编译源码，使用 `docker compose -p commerce-dataagent up -d --force-recreate app` 更新容器配置。普通启停则使用同项目的 `stop`、`start`，无需重新初始化。

回退时，只有确认数据库兼容才能仅换回旧应用镜像；已发生不兼容迁移时，使用匹配旧镜像和迁移前数据库/图片备份恢复。现有 Restore 脚本只接受受控引导后的空目标库，不能覆盖非空业务库，完整流程见 `docs/postgresql-deployment.md`。不要用 `down -v` 处理部署失败，它会删除该项目的数据卷。

## 本文核对范围

根据当前 Dockerfile、.dockerignore、Compose、前端 package.json、Maven 配置及 PostgreSQL 运维脚本整理；未执行构建、数据库迁移、模型调用或新部署。部署前按本文第 2 步修正构建上下文，然后逐步执行并检查结果。
