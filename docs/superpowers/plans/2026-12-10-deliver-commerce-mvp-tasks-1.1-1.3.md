# CommerceDataAgent Task 1 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans for this inline run. Steps use checkbox syntax for tracking.

**Goal:** 交付可演示的单应用工程、可重置的数据库样本，以及经过测试的顾客和后台身份边界。

**Architecture:** Java 单应用同步提供顾客端和后台的静态资源及 API。MySQL 保存账户、样本商品及用于验收资源归属的订单记录。Milvus 作为 Compose 服务提供连接能力。

**Tech Stack:** Java 21, Spring Boot 4.1.3, Vue 3.5, Vite 8, Node.js 24, pnpm 10, MySQL 8.4, Flyway, Milvus 2.6, JUnit, Jest.

**Spec:** [OpenSpec 任务](../../../openspec/changes/deliver-commerce-mvp/tasks.md)第 1 组及[设计](../../../openspec/changes/deliver-commerce-mvp/design.md)。

## Global Constraints

- 范围为 1.1–1.3。使用现有 CommerceDataAgent 项目目录。仓库当前无提交，执行记录以用例结果及此文件状态为准。
- 两端构建随一个 Spring Boot JAR 运行。演示配置从环境读取，样本凭据仅由 demo 迁移创建。
- Java 源码、Vue 应用位于 `src/`，JUnit、Jest 与容器验收位于 `tests/`。
- 任务完成后同步同名 OpenSpec 标签。功能实施从行为测试开始。

## Review Focus

- 非法顾客或运营身份进入错误端时不能获得对应角色资源。
- 用户猜测订单编号时，只能读取自己拥有的订单。
- 写接口要求会话及 CSRF 验证。
- 演示数据重置只能针对指定演示环境。
- 容器验收需要实际访问应用、MySQL 和 Milvus，两个前端都由同一个端口提供。

<!-- openspec-task: 1.1 -->
### Task 1: 同源应用和 Docker Compose

**Files:** `backend/pom.xml`、`backend/mvnw.cmd`、`frontend/package.json`、`frontend/pnpm-workspace.yaml`、`frontend/vite.config.mts`、`frontend/`、`backend/src/main/java/`、`Dockerfile`、`compose.yaml`、`docker/embedEtcd.yaml`、`backend/src/test/java/`、`tests/compose-smoke.ps1`。

- [x] 建立构建配置与 JUnit 路由用例，构建前端后用 Maven 验证同源页和存活检查的断言先失败。Expected: 缺少受测路由。
- [x] 实现最小 Boot 入口、顾客端与后台入口及容器配置。Expected: 两端构建成功，JUnit 读取同端口的两个入口。
- [x] 在独立 Compose 项目中构建应用，验证两个入口、MySQL 与 Milvus 活跃。Expected: 容器及对应用暴露的健康检查全部可用。

<!-- openspec-task: 1.2 -->
### Task 2: 数据库与演示数据

**Files:** `backend/src/main/resources/db/migration/`、`backend/src/main/resources/db/demo/`、`backend/src/main/resources/application-demo.yml`、`tests/compose-smoke.ps1`。

- [x] 添加演示数据和库存断言，先对空数据库运行。Expected: 样本查询因迁移或数据缺失而失败。
- [x] 添加版本化表结构与 demo 专用样本，配置可重置的隔离 Compose 项目。Expected: 可重复从空库得到固定顾客、运营和管理员账号、两个品类和固定 SKU 库存。
- [x] 验证在默认配置不会运行 demo 数据迁移，并在独立演示库复验初始数据。Expected: 普通数据库正常迁移并无演示数据，演示环境数据校验通过。

<!-- openspec-task: 1.3 -->
### Task 3: 身份权限与所有权

**Files:** `backend/src/main/java/` 身份与读订单端点、`frontend/` 登录入口及共享会话逻辑、`backend/src/test/java/`、`frontend/tests/unit/`、`tests/compose-smoke.ps1`。

- [x] 写 Compose HTTP 验收先断言顾客登录与本人订单、运营入口和管理员入口。Expected: 创建会话或访问控制尚未满足断言。
- [x] 通过 Spring Security 实现会话、CSRF、角色和资源归属，增加顾客端和后台登录界面。Expected: API 端到端验证匿名拒绝、顾客资源隔离、运营权限及发布权限。
- [x] 为前端会话请求编写 TypeScript/Jest 测试，确认缺少正确 CSRF 信息时先失败，再实现并运行 Maven、Jest、Compose 验收。Expected: 全部通过。

## 执行记录

- **1.1**。同源路由测试先失败后通过。两套 Vite 构建、Java 21 clean package 和 Compose 连通性均通过，Milvus 使用 2.6.23 Standalone 的嵌入式元数据与本地存储模式。
- **1.2**。空库先观察到演示表不存在，再通过 Flyway 初始化。独立新建演示库复现五个账号、两个品类、两个 SKU 的库存。独立默认库的账号和 SKU 均为零。
- **1.3**。接入前身份验收返回 404，前端会话用例先失败后通过。Compose 验证三个角色、两个顾客分别访问本人订单、跨顾客拒绝以及 CSRF 退出。独立复核补上另一位顾客能读取本人订单的前置证明。
- **执行位置**。第 1 组验收在创建初始提交前于本地执行，构建使用 Java 21。当前从仓库根目录可用 `pnpm --dir frontend test`、`.\backend\mvnw.cmd -f backend/pom.xml -B -ntp clean package` 和 `pnpm --dir frontend run e2e commerce-dataagent-mvp-test` 重跑。
