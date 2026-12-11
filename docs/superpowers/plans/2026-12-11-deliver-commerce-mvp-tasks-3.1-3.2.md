# 第 3 组共享指标查询与看板实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal**：交付四项初始指标的共享 MyBatis 查询与后台看板，以 ¥318 样本验证筛选、趋势、排行、同期与明细。

**Architecture**：MySQL 保存获准字段目录、结构化规则快照和当前版本指针。共享服务固定版本，校验字段、授权和北京时间半开区间，MyBatis 在数据库聚合。Vue 看板、同期比较与下钻共用该服务。

**Tech Stack**：Java 21、Spring Boot 4.1.3、MyBatis 4.0.0、MySQL 8.4、Vue 3.5、Element Plus 2.x、ECharts 6.x、JUnit、Playwright。

**Spec**：[经营规格](../../../openspec/changes/deliver-commerce-mvp/specs/commerce-analytics/spec.md) · [设计](../../../openspec/changes/deliver-commerce-mvp/design.md) · [MET-01 至 MET-07](../../mvp-test-plan.md#4-共享指标查询与看板)

## 全局约束

- 遵守根目录 `AGENTS.md`。新 DTO、VO、PO 默认普通类，显式类型、中文必要注释、循环优先。Controller、Service、Mapper 分层，MyBatis 绑定所有外部参数。
- 沿用 `backend/`、`frontend/` 和 `domain/dto|vo|po`。交易表和既有接口继续作为指标来源。
- 金额使用 BigDecimal。时间从北京时间转换成 UTC Instant，在 SQL 用 `>= start AND < end`。同期由固定 Clock 推导，周一开始，截至上周同一星期与时刻。
- 初始规则固定 V1。实付按成交明细金额求和，订单数按当前范围去重，销量按明细数量求和，退款按退款成功事件及原明细金额归属。
- 只允许 OPERATOR、ADMIN 查询经营数据。公共服务也校验身份，后续 Graph 通过相同入口调用。明细只含订单号、商品、分类、数量、成交金额和时间。
- 计划只覆盖 3.1–3.2。规则编辑和 Milvus 激活随第 4、6 组交付，本组提供持久化版本及规则读取基础。
- 当前聊天直接在 `codex/task3-shared-analytics` 分支执行。验收使用独立 Compose 项目，不影响现有演示数据。

## Review Focus

- 跨品类订单的订单数按每个范围独立去重。
- 支付和退款分日，改商品档案后仍读取历史分类与价格。
- 主区间和同期必须使用同一版本，边界时刻不得计入上界。
- 明细下钻须携带日期和品类商品筛选并重新鉴权，不返回地址及联系方式。
- 无交易返回零和空集合，数据库错误不能伪装成零。日期及分页有界，禁止任意字段或 SQL。

<!-- openspec-task: 3.1 -->
### Task 1: 字段目录、结构化规则与共享查询

**文件**：新增 `backend/src/main/resources/db/migration/V005__analytics_rules.sql`、`mapper/AnalyticsMapper.java`、`service/AnalyticsService.java`、`service/AnalyticsTimeRanges.java`、`service/MetricCalculator.java`、`config/AnalyticsConfiguration.java`、`controller/AnalyticsController.java`。数据类分别放 `domain/dto`、`domain/vo`、`domain/po`。测试放 `backend/src/test/java` 与 `tests/analytics-smoke.ps1`。

**接口**：`GET /api/admin/analytics/fields` 返回获准字段。共享服务 `query(AnalyticsQuery)` 接受日期、SKU、品类及同期选项，返回版本、实际条件、四项指标、同期、趋势、排行和数据更新时间。HTTP 入口为 `GET /api/admin/analytics/dashboard`。默认最近七个北京时间自然日，显式日期的结束日包含当天，本周同期用服务端当前时刻。

- [x] 先写 MET-01–06 HTTP 用例，在现有应用观察 dashboard 返回 404。JUnit 测试北京时间、周一、上周同刻和分母零，并观察 RED。
- [x] 追加字段、规则、发布指针迁移。规则声明事件、时间字段、值字段、聚合或组合操作，校验类型、依赖和环路，所有 SQL 字段由代码白名单选择。
- [x] 实现同一只读事务内的固定版本、四项聚合和同期计算。基础聚合支持 SUM、COUNT、COUNT_DISTINCT，组合支持 ADD、SUBTRACT、RATIO，零分母返回 null 与说明。
- [x] 在独立 MySQL 8.4 中断言 ¥318、1 笔、3 件、跨日退款、¥258 家居、去重、快照和比较 ¥218；零基期百分比为空。记录 GREEN 后提交本任务代码。

<!-- openspec-task: 3.2 -->
### Task 2: 看板筛选、日趋势、排行和授权明细

**文件**：新增 `frontend/admin/AnalyticsScreen.vue`、`frontend/admin/AnalyticsChart.vue`、`frontend/shared/analytics-client.ts`、`frontend/tests/browser/analytics.spec.cjs`。修改管理入口、共享查询和 Mapper。明细接口为 `GET /api/admin/analytics/details`，绑定指标、相同日期、SKU、品类、分页与版本。

**界面**：沿用后台蓝灰与系统中文字体，左对齐筛选和数值。四项指标为同一行，日趋势与排行并列，明细位于图表下方。日期、商品、品类均有标签，空结果明确提示，可刷新和重试。Element Plus 提供日期和表格，ECharts 提供趋势。

- [x] 先写 MET-07 浏览器用例，确认后台还没有经营看板入口，记录 RED。HTTP 新增无数据、下钻筛选、分页和跨角色拒绝用例。
- [x] 实现服务器聚合的日趋势、商品和品类排行、白名单明细、规则版本与新鲜度反馈。当前待发货及退款待审核数另作当前快照。
- [x] 接入前端筛选、基本图表、排行点击下钻、分页和失败反馈。商品与品类选项来自历史成交维度，保持历史样本可筛选。
- [x] 跑前后端测试及构建、真实 MySQL、已有交易回归和 Playwright。独立审查并修复重要问题，完成后提交并同步 `tasks.md` 的 3.1–3.2。

## 验收与记录

从仓库根目录运行 `pnpm --dir frontend test`、`pnpm --dir frontend build`、`.\backend\mvnw.cmd -f backend/pom.xml clean package`。Compose 项目使用 `commerce-dataagent-task3-test`、端口 18087。执行 `tests/analytics-smoke.ps1`、`tests/trade-smoke.ps1`，Playwright 使用 `COMMERCE_TEST_URL=http://127.0.0.1:18087`。每轮 RED、GREEN 与实现决定记录在本计划工作日志。

### 2026-12-11 验收结果

- HTTP RED 为未实现的 dashboard 返回 404，页面 RED 为找不到经营看板按钮。实现后 MET-01 至 MET-07 全部通过。
- JUnit 共 19 个测试、Jest 2 个测试通过，前后端构建成功。真实 MySQL 8.4 上通过基础环境、角色权限、SHOP-01 至 SHOP-08 和 MET-01 至 MET-07 回归。
- Playwright 在 Chrome 上通过 5 个用例，覆盖交易流程、看板筛选、排行下钻、空区间及选项失败重试。已查看截图核对看板布局。
- 规则表集成验证包含 V1 与候选测试版本的当前查询、同版比较及固定版本明细，候选测试数据在结束后清理。
- 下钻边界 RED 为排他上界仍返回两条明细，修复后使用返回的精确起止时刻和版本。相对时间及分页固定原区间，日下钻取原区间和当天的交集。
- 独立审查问题已处理，包含相对时间漂移、选项失败丢失、初始化重复请求和零分母说明。
- 运行选择为当前目录内的独立分支及隔离 Compose 项目。MySQL 集成使用 Compose，单元测试使用固定 Clock，浏览器时区计算遵循北京时间。
- 前端按进入经营看板时异步加载图表。构建仍报告约 688 KB 的看板代码块体积提示，gzip 约 234 KB。
