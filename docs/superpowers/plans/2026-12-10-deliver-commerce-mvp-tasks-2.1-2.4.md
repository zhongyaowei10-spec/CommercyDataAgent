# 最小交易与履约实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**目标**：让顾客从商城生成 ¥318 待支付订单，走通支付、关单、发货收货和独立订单的次日整单退款。

**实现方式**：同源 Vue 页面调用 Spring MVC 接口。交易服务在同一 MySQL 事务内经 MyBatis 写入订单、商品与地址快照、库存和资金事件。库存按 SKU 主键升序加锁，生命周期操作先锁订单行再检查状态。

**技术栈**：Java 21、Spring Boot 4.1.3、MyBatis Spring Boot Starter 4.0.0、MySQL 8.4、Flyway、Vue 3、Playwright。

**规格**：[顾客选购](../../../openspec/changes/deliver-commerce-mvp/specs/storefront-checkout/spec.md) · [履约](../../../openspec/changes/deliver-commerce-mvp/specs/order-fulfillment/spec.md) · [测试计划](../../mvp-test-plan.md#3-交易库存与权限)

## 共用约束

- 顾客 API 从登录身份取用户，查询、下单及状态操作限制在本人订单，非本人的订单返回 404。履约 API 只允许管理员与运营人员，所有 POST 保留 CSRF 校验。
- Flyway 从现有 V001 追加迁移并保留历史演示订单。应用层所有数据库读写使用 MyBatis 参数绑定。确认库存扣减与恢复时保留非负约束。
- 数据库集成用例运行在独立 Compose 项目真实 MySQL 8.4 上，通过 HTTP 调用正式应用。测试只在该项目设置竞争、改价和历史日期样本。浏览器用例走现有登录页面和两个同源入口。
- 交易从 `PENDING_PAYMENT` 开始。模拟支付进入 `PENDING_SHIPMENT`，关单进入 `CLOSED`，然后各自沿合法状态处理。支付和退款金额由订单快照确定。
- 使用独立 Compose 验收环境，记录 RED 和 GREEN 证据后再勾选 OpenSpec。

## 验收命令

在 PowerShell 中用 Java 21 构建。新建独立测试项目时，在交易用例之前执行基础验收，使库存种子断言基于初始数据。

```powershell
pnpm --dir frontend install --frozen-lockfile
pnpm --dir frontend test
pnpm --dir frontend build
.\backend\mvnw.cmd -f backend/pom.xml clean package
$env:COMMERCE_PORT = '18082'
docker compose -p commerce-dataagent-task2-final-test up -d --build --wait
pnpm --dir frontend run e2e commerce-dataagent-task2-final-test
pwsh -NoProfile -File tests/trade-smoke.ps1 -Stage all
pnpm --dir frontend exec playwright install chromium
pnpm --dir frontend exec playwright test tests/browser/trade.spec.cjs --workers=1
```

若使用已安装的 Google Chrome，在运行 Playwright 前设置 `$env:COMMERCE_BROWSER_CHANNEL = 'chrome'`。自定义测试端口时设置 `COMMERCE_TEST_URL`。

## Review Focus

- 第二个 SKU 不足时第一个 SKU 的预占与整单写入都应回滚。
- 提交后篡改或过期的单价应被拒绝，新价格必须重新确认。
- 支付与关单同时到达时只能提交一个有效状态转换。
- 待审核或已批准退款的订单不能发货，驳回后恢复可发货。
- 退款重试和订单查询同时运行时，事件、库存和顾客看到的状态应一致。
- 结算时售罄的 SKU 从当前选择清除，其余商品和地址保留。审核提交固定到页面显示的那笔退款申请。V001 订单缺失的下单时间继续留空。

<!-- openspec-task: 2.1 -->
### Task 1: 演示商品浏览、下单和订单页面

**文件**：`backend/src/main/resources/db/migration/V002__checkout.sql`、`backend/src/main/java/com/commerce/dataagent/` 中的订单接口、服务与 Mapper、`frontend/shop/ShopScreen.vue`、`frontend/shared/AccessScreen.vue`、`frontend/shared/trade-client.ts`、`tests/trade-smoke.ps1`、`frontend/tests/browser/trade.spec.cjs`。

**接口**：`GET /api/customer/catalog` 返回 SKU、品类、单价和可售量。`POST /api/customer/orders` 接收 `items[{skuId,quantity,unitPrice}]` 和 `address{recipient,phone,street}`，返回订单详情和 `201`。顾客列表及详情保留 `orderNumber/status/totalAmount`，详情附带快照和下单时间。

- [x] 写 `SHOP-01` 接口与页面测试，覆盖 ¥318、两条 SKU、地址、自有订单列表和跨账号 404。
- [x] 启动独立 Compose 环境，对现有应用运行用例，观察缺少目录、结算入口的 RED。
- [x] 用 MyBatis 实现快照落库和预占事务，在登录界面挂载商品选择、地址表单和订单列表详情。
- [x] 构建应用，重跑 `SHOP-01` 的 HTTP 和浏览器验收，确认 GREEN。

<!-- openspec-task: 2.2 -->
### Task 2: 真实 MySQL 校验、原子预占和历史快照

**文件**：`tests/trade-smoke.ps1`、`backend/src/main/java/com/commerce/dataagent/service/CheckoutService.java`、`backend/src/main/java/com/commerce/dataagent/mapper/CatalogMapper.java`。

**接口**：`409` 携带价格变化或库存不足原因。未变化的价格只作为重验条件，金额由锁定后读取的当前价计算。

- [x] 新增 `SHOP-02` 和 `SHOP-08`，覆盖价格变动、真实并发抢最后一件、第二个 SKU 不足回滚、以及改名、改价和改分类后历史快照。
- [x] 运行新增用例，记录缺少价格确认时的 RED。
- [x] 校验输入价格和锁定行的单价一致，确认固定锁顺序、库存条件更新以及整单回滚。
- [x] 重跑并发与回滚用例，核对数据库只有一笔抢购成功且快照未被新档案覆盖。

<!-- openspec-task: 2.3 -->
### Task 3: 模拟支付及待支付关单

**文件**：`backend/src/main/resources/db/migration/V003__order_payments.sql`、`backend/src/main/java/com/commerce/dataagent/service/OrderLifecycleService.java`、`backend/src/main/java/com/commerce/dataagent/mapper/OrderLifecycleMapper.java`、`backend/src/main/java/com/commerce/dataagent/controller/CustomerOrderController.java`、`frontend/shop/ShopScreen.vue`、`tests/trade-smoke.ps1`。

**接口**：顾客 `POST /api/customer/orders/{number}/pay` 或 `/close`。支付和关单只允许待支付订单，同一订单的支付成功事件唯一。重复支付成功返回当前原订单状态。支付扣减实存和预占，关单只释放预占。

- [x] 先写 `SHOP-03`、`SHOP-04`，覆盖 ¥318 一次支付、关单后再次购买以及支付与关单互斥。
- [x] 在尚无两个 POST 的应用执行并记录 RED。
- [x] 实现订单锁、资金事件、库存转换和商城按钮。事件和状态更新使用同一事务。
- [x] 验证资金事件、实存与预占，并通过支付与关单并发测试。

<!-- openspec-task: 2.4 -->
### Task 4: 手工发货、确认收货及未发货整单退款

**文件**：`backend/src/main/resources/db/migration/V004__order_fulfillment.sql`、`backend/src/main/java/com/commerce/dataagent/` 中的履约接口、服务与 Mapper、`frontend/admin/FulfillmentScreen.vue`、`frontend/shop/ShopScreen.vue`、`tests/trade-smoke.ps1`、`frontend/tests/browser/trade.spec.cjs`。

**接口**：运营在 `/api/admin/fulfillment/orders` 查看和操作订单，支持 `/{number}/ship`、`/{number}/refund-review`、`/{number}/refund`。顾客通过 `/api/customer/orders/{number}/receive` 或 `/refund-request` 确认收货或提交退款原因。审核记录保存人员、决定、理由和时间。

- [x] 先写 `SHOP-05` 到 `SHOP-07`。分别构造已支付的履约订单与 ¥318 退款订单，退款用例将真实支付事件准备到北京时间前一天，检查退款事件的实际时间、审核记录、重复回补及角色隔离。
- [x] 执行新增用例，观察发货和退款尚未接入的 RED。
- [x] 实现运单、退款审核及成功事件与库存回补，在两端页面接入合法操作和可见结果。
- [x] 重跑第 2 组所有用例、前后端构建和既有 Compose 验收。核对 OpenSpec 标签 2.1–2.4 的步骤及独立代码审查，确认后更新 `tasks.md`。

## 2026-12-10 验收记录

- 2.1 商品目录初次返回 404，浏览器找不到数量控件。接入 MyBatis 查询与购买页面后，接口和浏览器均创建 ¥318 待支付订单。
- 2.2 旧价格曾返回 201，服务端重验后返回 409。MySQL 验证单件竞争只成功一单、第二个 SKU 不足时整单回滚、已支付快照仍按原家居分类保留 ¥258。
- 2.3 模拟支付接口初次返回 404。实现后验证 ¥318 成功事件唯一、关单库存复售、支付和关单并发互斥。
- 2.4 确认收货接口初次返回 404，浏览器未找到履约订单。实现后验证发货收货、北京时间次日退款、审核记录、发货与退款申请互斥和重复退款只回补一次。
- 独立审查补充了售罄后继续结算、退款旧申请审核、历史订单空日期的失败用例，也核对了运营可见的实际退款事件金额。修复后全部通过。
- Java 和 Jest 各通过 2 个现有测试，前端两端构建与后端打包通过。独立真实 MySQL 8.4 Compose 环境通过 3 项基础烟测、SHOP-01 至 SHOP-08，并在 Chrome 上通过 3 个 Playwright 用例。
