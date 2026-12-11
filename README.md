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
- `service` 处理账号认证、依赖探测、交易查询及订单事务。
- `mapper` 定义 MyBatis 查询、更新和结果映射。
- `domain/vo` 定义接口返回视图，`domain/dto` 定义请求及服务层传输类型，`domain/po` 定义 MyBatis 持久化对象及查询投影。
- `config` 放置 Spring 配置，例如安全规则。
- `exception` 放置业务异常及其错误响应。

## 本地演示

准备 JDK 21、Node.js 24、pnpm、PowerShell 7 和能运行 Linux 容器的 Docker Desktop。从仓库根目录构建并启动演示环境。

```powershell
pnpm --dir frontend install --frozen-lockfile
pnpm --dir frontend build
.\backend\mvnw.cmd -f backend/pom.xml clean package
docker compose -p commerce-demo up -d --build --wait
```

- 顾客端打开 [商城](http://localhost:8080/)。
- 运营与管理员打开[管理后台](http://localhost:8080/admin/)。
- [依赖健康检查](http://localhost:8080/api/health)显示应用到 MySQL 与 Milvus 的连接状态。

后台登录后选择「经营看板」，可按日期、商品和成交品类查询实付金额、支付订单数、销量及退款金额。支持日趋势、商品和品类排行、上周同期比较与交易明细。页面展示本轮规则版本，下钻沿用本轮起止时刻及规则版本。

演示用户为 `customer-a`、`customer-b`、`operator-a`、`operator-b`、`admin`，密码均为 `CommerceDemo123!`。账户与种子订单仅由 `demo` 配置初始化。用顾客 A 登录后可读取 `/api/customer/orders/DEMO-ORDER-A`。两个后台角色可通过各自授权的访问接口验证权限。

## 验证

```powershell
pnpm --dir frontend test
.\backend\mvnw.cmd -f backend/pom.xml test
pnpm --dir frontend run e2e commerce-demo
```

共享指标与看板验收使用独立的测试 Compose 项目。

```powershell
pwsh -NoProfile -File tests/analytics-smoke.ps1 -ProjectName commerce-dataagent-task3-test
$env:COMMERCE_TEST_URL = 'http://127.0.0.1:18087'
$env:COMMERCE_TEST_PROJECT = 'commerce-dataagent-task3-test'
pnpm --dir frontend exec playwright test tests/browser/analytics.spec.cjs --workers=1
```

可通过不同的 Compose 项目名和端口初始化一组全新的演示数据。

```powershell
$env:COMMERCE_PORT = '18082'
docker compose -p commerce-demo-fresh up -d --build --wait
pnpm --dir frontend run e2e commerce-demo-fresh
```

将 `COMMERCE_PROFILE` 设为 `default` 后用新的 Compose 项目启动，可验证只运行基础迁移。既有演示库应继续用 `demo` 配置。
