# CommerceDataAgent

CommerceDataAgent 的顾客端和管理后台由同一个 Spring Boot 应用提供。本地演示环境使用 MySQL 8.4 与 Milvus Standalone。

## 项目结构

`CommerceDataAgent/` 是 Git 仓库根目录。

- `frontend/` 管理 pnpm、Vite 和前端测试，下设商城 `shop/`、管理后台 `admin/` 和共享组件 `shared/`。
- `backend/` 管理 Maven，`src/main/` 存放 Java 源码、应用配置与数据库迁移，`src/test/` 存放 Java 测试。
- `docs/` 存放[产品需求](docs/product-requirements.md)、[实现技术栈](docs/implementation-stack.md)和 [MVP 测试计划](docs/mvp-test-plan.md)。
- `openspec/` 存放项目规格，`tests/` 存放跨模块验收脚本。
- 根目录下的 `Dockerfile` 与 `compose.yaml` 定义应用镜像和本地服务，`docker/` 存放容器依赖的配置。

两端由 Vite 分别构建，并由 Maven 归入同一 Spring Boot 应用的静态资源。

### 后端分层

Java 源码位于 `backend/src/main/java/com/commerce/dataagent`，启动类 `CommerceApplication` 在根包。

- `controller` 接收 HTTP 请求并返回响应，业务接口通过服务层读取和写入数据。
- `service/order` 处理订单与交易事务，`service/analytics` 处理经营分析，`service/knowledge` 处理知识维护与构建，`service/health` 汇总依赖健康状态。
- `integration/embedding` 封装 Embedding 调用及测试实现，`integration/vector` 封装 Milvus 索引与健康探测。
- `job` 放置定时任务入口，通过 Service 编排业务；`security` 放置账号认证与权限检查。
- `domain/rule/analytics` 放置指标校验、业务时间区间及金额计算规则。
- `mapper` 定义 MyBatis 查询、更新和结果映射。
- `domain/entity` 定义以单表业务记录为主体的持久化实体，类名直接使用业务名称（如 `Order`），不加 `Entity` 后缀；`domain/dto` 定义请求及服务层传输类型，`domain/vo` 定义接口返回视图，`domain/po` 定义联表、聚合及裁剪查询投影。
- `config` 放置 Spring 配置，例如安全规则。
- `exception` 放置业务异常及其错误响应。

测试包与生产代码对应。运行 Maven 测试时，`PackageBoundariesTest` 自动检查包职责、依赖方向及包循环；ArchUnit 仅作为测试依赖使用。

## 本地演示

准备 JDK 21、Node.js 24、pnpm、PowerShell 7 和能运行 Linux 容器的 Docker Desktop。从仓库根目录构建并启动演示环境。
port:8080
```powershell
$env:JAVA_HOME = 'C:\Users\wodoux\.jdks\jdk-21.0.13.1+2'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
pnpm --dir frontend install --frozen-lockfile
pnpm --dir frontend build
.\backend\mvnw.cmd -f backend/pom.xml clean package
docker compose -p commerce-demo up -d --build --wait
```

- 顾客端打开 [商城](http://localhost:8080/)。
- 运营与管理员打开[管理后台](http://localhost:8080/admin/)。
- [依赖健康检查](http://localhost:8080/api/health)显示应用到 MySQL 与 Milvus 的连接状态。

Compose 按 etcd → Milvus → 应用的顺序等待健康检查后启动。etcd 使用独立容器，避免内置 etcd 尚未完成选主时导致 Milvus 报 `panic: etcdserver: leader changed`（退出码 134）。etcd 沿用 `milvus-data` 卷中的 `/var/lib/milvus/etcd` 目录，已有元数据与向量文件继续保留。更新配置后执行 `docker compose -p commerce-demo up -d --wait` 即可应用，无需删除数据卷。

后台登录后选择「经营看板」，可按日期、商品和成交品类查询实付金额、支付订单数、销量及退款金额。支持日趋势、商品和品类排行、上周同期比较与交易明细。页面展示本轮规则版本，下钻沿用本轮起止时刻及规则版本。

管理员可进入「知识与规则」，维护指标释义、业务别名、问法库和数据库字段口径，编辑指标规则并对比试算，提交候选索引、查看失败原因和重试。候选达到 `INDEXED` 后可检索验证；生效版本切换由第 6.1 组实现。

### 后台模块地址与页面现场

`/admin/` 登录后默认进入订单履约，也支持直接定位模块：

- [订单履约](http://localhost:8080/admin/#/fulfillment)：`/admin/#/fulfillment`。
- [经营看板](http://localhost:8080/admin/#/analytics?period=THIS_WEEK)：`/admin/#/analytics?period=THIS_WEEK` 表示本周截至当前；`RECENT_7_DAYS` 表示最近七天。
- [知识与规则](http://localhost:8080/admin/#/knowledge)：`/admin/#/knowledge`，仅管理员可用。

看板成功查询后，地址记录已应用筛选。例如 `/admin/#/analytics?startDate=2026-12-01&endDate=2026-12-12&categoryId=1&compare=true` 表示指定日期、品类与上周同期比较。只编辑筛选或查询失败不会提交新地址；浏览器前进、后退会恢复对应模块与筛选。非法模块或筛选会回退并提示，运营打开知识地址会回到履约，地址不能绕过权限检查。

同一登录会话内切换模块会保留履约选中订单、未提交运单、看板筛选与明细页码，以及知识表单输入；返回页面不会自动保存或重复提交操作。刷新页面则只从地址恢复模块与看板筛选，重新读取服务端数据，未提交表单和原结果不会跨刷新保留。相对区间会重新计算截至时刻，新结果展示本次的实际范围、规则版本和查询时间。

退出成功、会话失效或重新核对到不同身份后，页面现场会清理；退出失败保留当前现场。后台重新获得焦点或回到可见状态时会核对身份。知识候选状态仅在该模块可见时轮询，返回时更新状态并保留编辑输入。

构建候选前，将根目录 `.env.example` 复制为 `.env`，填写 `COMMERCE_EMBEDDING_ENDPOINT`（完整的 OpenAI 兼容 embeddings 接口地址）、`COMMERCE_EMBEDDING_API_KEY`、`COMMERCE_EMBEDDING_MODEL` 和匹配模型的 `COMMERCE_EMBEDDING_DIMENSIONS`。启动后配置生效。缺少配置会使构建明确失败，商城与当前看板仍可使用。模型和维度随候选冻结，变更后应创建新候选。

### 测试账号

- 顾客：`customer-a`、`customer-b`，登录[商城](http://localhost:8080/)，可购买商品、查看自己的订单及申请退款。
- 运营：`operator-a`、`operator-b`，登录[管理后台](http://localhost:8080/admin/)，可处理订单履约、退款审核及查看经营看板。
- 管理员：`admin`，登录管理后台，除运营功能外，还可维护知识与指标规则、构建候选索引。

以上账号的统一密码为 **`CommerceDemo123!`**。

账号与种子订单仅由 `demo` Profile 的数据库迁移初始化，Docker Compose 默认启用该 Profile。通过 IDEA 或命令行直接启动时，需启用 `demo`，例如添加启动参数 `--spring.profiles.active=demo`，并连接对应的演示数据库。这些账号仅用于本地演示和测试。

用 `customer-a` 登录后可读取 `/api/customer/orders/DEMO-ORDER-A`。不同角色可通过各自授权的访问接口验证权限。

## 验证

交易与库存补齐增加了商品、SKU、库存调整及流水入口 `/admin/#/business`，运营与管理员可用。下单预占、支付扣减、关单释放及退款回补在同一业务事务中记录流水；模拟失败会保留尝试记录，重试须显式使用新幂等键。新表和新增字段均有简短中文 COMMENT。

Agent 新增可选 SQL 模式，沿用现有会话和七节点 Graph，查询使用独立只读账号、版本化目录和投影视图，SQL 默认关闭。部署先由数据库管理员执行 [只读视图授权模板](scripts/provision-query.sql)，再配置 `commerce.sql.enabled/url/username/password`；管理员通过 Agent 页面准备独立 SQL 目录索引。查询账号不得复用业务写账号或携带写权限。未通过真实模型评测门槛时，不将 SQL 设为默认入口。

固定账本、规模数据、100 案例及运行方法见 [评测说明](evaluation/README.md)。本次实现及实际验证边界见 [交易与 SQL 验证记录](docs/business-sql-validation.md)。

```powershell
pnpm --dir frontend test
.\backend\mvnw.cmd -f backend/pom.xml test
pnpm --dir frontend run e2e commerce-demo
```

后台页面现场与会话边界的前端回归使用拦截 API，不连接演示后端、不写入业务数据。安装 Chrome 后运行以下命令；也可通过 `COMMERCE_BROWSER_CHANNEL=msedge` 选用已安装的 Edge。测试会在 `127.0.0.1:5184` 启动并关闭独立 Vite 服务。

```powershell
pnpm --dir frontend exec playwright test --config playwright.workspace.config.cjs
```

共享指标与看板验收使用独立的测试 Compose 项目。

```powershell
pwsh -NoProfile -File tests/analytics-smoke.ps1 -ProjectName commerce-dataagent-task3-test
$env:COMMERCE_TEST_URL = 'http://127.0.0.1:18087'
$env:COMMERCE_TEST_PROJECT = 'commerce-dataagent-task3-test'
pnpm --dir frontend exec playwright test tests/browser/analytics.spec.cjs --workers=1
```

可通过不同的 Compose 项目名和端口初始化一组全新的演示数据。

知识配置与索引验收使用真实 MySQL、Milvus 和显式测试 Embedding。以下脚本会停启指定测试项目的 Milvus，验证失败重试；使用独立项目运行。

```powershell
$env:COMMERCE_PORT = '18088'
$env:COMMERCE_PROFILE = 'demo,knowledge-index-test'
docker compose -p commerce-dataagent-task4-test up -d --build --wait
pwsh -NoProfile -File tests/knowledge-smoke.ps1 -ProjectName commerce-dataagent-task4-test
$env:COMMERCE_TEST_URL = 'http://127.0.0.1:18088'
$env:COMMERCE_TEST_PROJECT = 'commerce-dataagent-task4-test'
pnpm --dir frontend exec playwright test tests/browser/knowledge.spec.cjs --workers=1
```

`knowledge-index-test` 使用确定性的测试向量，只用于验证索引协议、版本过滤与恢复。默认配置使用远程 Embedding；真实模型的中文语义召回和 Graph 多轮问数在第 5 组验收。

```powershell
$env:COMMERCE_PORT = '18082'
docker compose -p commerce-demo-fresh up -d --build --wait
pnpm --dir frontend run e2e commerce-demo-fresh
```

将 `COMMERCE_PROFILE` 设为 `default` 后用新的 Compose 项目启动，可验证只运行基础迁移。既有演示库应继续用 `demo` 配置。

### 对话与输出选项

经营问数由一个会话入口处理聊天、口径解释、查数和 SQL 生成。输入框下“仅生成 SQL”“仅返回查询结果”为互斥单选，初始均未选；“恢复默认”解除选择。未选时按本轮文字要求决定，普通查数默认 SQL 和结果一起返回，明确生成 SQL 默认只生成；界面选择优先于文字。只生成仍须校验并标记“未执行”，仅结果在历史和重试也隐藏 SQL/参数。闲聊不触发数据库查询。
