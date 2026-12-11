# 商城与管理后台界面改版实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 在保留 `/shop/`、`/admin/` 双入口与全部现有行为契约的前提下，把商城改成传统电商货架、把管理端改成数据工作台。

**Architecture:** 用 `shared/ui/tokens.css` 提供两套主题变量，`shop/ShopShell.vue` 与 `admin/AdminShell.vue` 承载两端页面骨架；`AccessScreen` 只负责登录态并把 `session/signOut` 通过 slot props 交给业务页。商品卡、购物车抽屉、状态 pill、品牌标识抽成小组件，其余样式留在各 Screen 的 scoped style。后端、路由、静态资源与既有 Playwright 选择器不动。

**Tech Stack:** Vue 3.5 `<script setup>` + TypeScript、Vite 多 mode 构建、原生 CSS 变量、Playwright 1.65、Jest（shared 客户端单测）。

**Spec:** `docs/superpowers/specs/2026-12-11-storefront-workbench-redesign-design.md`

## Global Constraints

- 不新增运行时依赖，不启用 Element Plus，不引入 CSS 框架。
- 不改 `frontend/vite.config.mts` 的 `root`/`base`，不改任何后端接口与 DTO。
- 不修改 `frontend/tests/browser/*.spec.cjs` 中已有断言与选择器；只能新增 spec 文件。
- 文案保持中文；金额仍用 `trade-client` 的 `yuan()`；状态文案用 `statusText`。
- Playwright 默认视口 1280×720：导航按钮、`数量` spinbutton、`提交订单` 在该宽度必须可见可点。
- 回归命令（应用已在 18090 运行、使用 task5 库时）：
  `COMMERCE_TEST_URL=http://127.0.0.1:18090 COMMERCE_TEST_PROJECT=commerce-dataagent-task5-test COMMERCE_BROWSER_CHANNEL=chrome pnpm --dir frontend exec playwright test --workers=1`
- 单测/构建：`pnpm --dir frontend test`、`pnpm --dir frontend build`。
- 预览回路：Playwright 跑的是 Spring Boot 内嵌静态资源，改了 Vue 必须重新 `pnpm --dir frontend build` → `mvn -DskipTests package` → 重启 18090 应用。Task 1 创建 `scripts/ui-preview.ps1` 封装这三步；每个需要在浏览器验证的任务先运行 `pwsh -NoProfile -File scripts/ui-preview.ps1`。

## Review Focus

1. **DOM 重构后 accessible name 丢失** —— nav 按钮、`数量` spinbutton、`合计 ¥258.00`、`region 订单详情` 等被包进新容器后仍必须能被 `getByRole/getByText` 命中；每个任务以对应 spec 收口，Task 11 跑全量。
2. **AccessScreen slot 契约变化导致角色门禁失效** —— `知识与规则` 只对 ADMIN 渲染、非 ADMIN 进入 `/admin/` 仍被拦；Task 6 与 Task 9 分别跑 analytics/agent 与 knowledge 的运营视角用例。
3. **购物车与表单数量不同步** —— 抽屉改数量必须立刻反映到 `合计`、售罄 SKU 不可加购；Task 4 的 `shop-cart.spec.cjs` 断言角标、合计与 Esc 关闭。
4. **1280 宽度的响应式收起把导航藏掉** —— rail 在 ≥1200 保持 232px；折叠只在 <1200 生效，任务完成时用默认视口跑 spec 即验证。
5. **抽屉焦点与滚动** —— 打开时焦点进入抽屉、Esc 关闭、关闭后回到触发按钮；Task 4 测试覆盖，Task 11 手工快速验证。

---

### Task 1: 设计令牌与主题接入

**Files:**
- Create: `frontend/shared/ui/tokens.css`
- Modify: `frontend/shop/main.ts`, `frontend/admin/main.ts`

**Interfaces:**
- Produces: CSS 变量 `--bg/--surface/--ink/--muted/--line/--accent/--accent-ink/--accent-soft/--ok/--warn/--err`，主题类 `.theme-shop` / `.theme-admin`，工具类 `.num`（tabular-nums）、`.muted`、`.pill`。

- [ ] **Step 1: 写 `tokens.css`**

按设计文档 §3.1 写入两套变量，追加：

```css
* { box-sizing: border-box; }
body { margin: 0; font-family: var(--font-sans); }
.num { font-variant-numeric: tabular-nums; }
.muted { color: var(--muted); }
```

- [ ] **Step 2: 两端入口引入并挂主题类**

`shop/main.ts` 在 mount 前 `document.body.classList.add('theme-shop')` 并 `import '../shared/ui/tokens.css'`；`admin/main.ts` 同理用 `theme-admin`。

- [ ] **Step 3: 验证构建**

Run: `pnpm --dir frontend build`
Expected: shop 与 admin 两次 build 均成功。

- [ ] **Step 4: 写预览脚本 `scripts/ui-preview.ps1`**

```powershell
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$env:JAVA_HOME = 'C:\Users\wodoux\.jdks\jdk-21.0.13.1+2'
Push-Location $root
pnpm --dir frontend build; if ($LASTEXITCODE -ne 0) { throw 'frontend build failed' }
& .\backend\mvnw.cmd -f backend/pom.xml -q -DskipTests package; if ($LASTEXITCODE -ne 0) { throw 'package failed' }
$listener = Get-NetTCPConnection -LocalPort 18090 -State Listen -ErrorAction SilentlyContinue
if ($listener) { Stop-Process -Id $listener.OwningProcess -Force }
Start-Process -FilePath "$env:JAVA_HOME\bin\java.exe" -ArgumentList @(
  '-jar','backend/target/commerce-dataagent-0.1.0-SNAPSHOT.jar','--server.port=18090',
  '--spring.profiles.active=demo,knowledge-index-test,agent-model-test',
  '--spring.datasource.url=jdbc:mysql://127.0.0.1:13309/commerce',
  '--spring.datasource.username=commerce','--spring.datasource.password=commerce-local',
  '--commerce.milvus.host=127.0.0.1','--commerce.milvus.port=19539',
  '--commerce.milvus.health-url=http://127.0.0.1:19099/healthz'
) -RedirectStandardOutput "$env:TEMP\ui-preview.log" -RedirectStandardError "$env:TEMP\ui-preview.err" -WindowStyle Hidden
for ($i = 0; $i -lt 60; $i++) {
  try { Invoke-WebRequest http://127.0.0.1:18090/api/health -TimeoutSec 2 -UseBasicParsing | Out-Null; 'preview UP'; exit 0 } catch {}
  Start-Sleep 1
}
throw 'preview did not start: see %TEMP%\ui-preview.log'
```

- [ ] **Step 5: 提交**

```bash
git add frontend/shared/ui/tokens.css frontend/shop/main.ts frontend/admin/main.ts scripts/ui-preview.ps1
git commit -m "feat(ui): add design tokens and theme wiring"
```

---

### Task 2: AccessScreen 登录卡与全宽工作区

**Files:**
- Modify: `frontend/shared/AccessScreen.vue`
- Modify: `frontend/shop/main.ts`, `frontend/admin/main.ts`
- Modify: `frontend/shop/ShopScreen.vue`（仅加 props 声明）
- Modify: `frontend/admin/AdminScreen.vue`（仅加 props 声明）
- Test: `frontend/tests/browser/trade.spec.cjs`（现有，SHOP-01）

**Interfaces:**
- Produces: 默认 slot 的 props `{ session: Session; signOut: () => Promise<void> }`。
- Consumes: `createSessionClient()`（不变）。

- [ ] **Step 1: 改模板结构**

未登录：品牌化登录卡（`.access.theme-*` 背景 + 白卡 + 品牌标题 + 用户名/密码/登录按钮）。已登录且 `allowed`：直接渲染 `<slot :session="current" :sign-out="signOut" />`，不再套 `.panel` 白卡；`!allowed` 保留原文案与切换链接。

- [ ] **Step 2: 登录态下移除重复标题与用户行**

用户名、角色、退出登录移入各端 shell（Task 3/6），AccessScreen 已登录分支不再渲染 `<h1>`、`<p>{{ username }}`、`退出登录` 按钮。

- [ ] **Step 3: 更新两端入口传 slot props**

`shop/main.ts`：
```ts
{ default: ({ session, signOut }) => h(ShopScreen, { session, signOut }) }
```
`admin/main.ts` 同理传 `role`、`session`、`signOut`。

同时在 `ShopScreen.vue` 声明 `defineProps<{ session: Session; signOut: () => Promise<void> }>()`，在 `AdminScreen.vue` 的 props 类型中加入 `session: Session` 与 `signOut: () => Promise<void>`（Task 3/6 再使用它们）。

- [ ] **Step 4: 运行 SHOP-01**

Run: `pwsh -NoProfile -File scripts/ui-preview.ps1`，然后
`... playwright test tests/browser/trade.spec.cjs -g "SHOP-01" --workers=1`
Expected: PASS（此时页面仍是旧版内容，证明登录与提交流程未被破坏）。

- [ ] **Step 5: 提交**

```bash
git add frontend/shared/AccessScreen.vue frontend/shop/main.ts frontend/admin/main.ts frontend/shop/ShopScreen.vue frontend/admin/AdminScreen.vue
git commit -m "refactor(auth): hand session to shells via slot props"
```

---

### Task 3: 商城骨架 ShopShell

**Files:**
- Create: `frontend/shared/ui/Brand.vue`, `frontend/shop/ShopShell.vue`
- Modify: `frontend/shop/ShopScreen.vue`（包壳，内容不动）

**Interfaces:**
- `Brand` props: `{ name: string; sub?: string; tone: 'shop' | 'admin' }`。
- `ShopShell` props: `{ session: Session; cartCount: number }`；emits: `open-cart`、`sign-out`；默认 slot 为页面主体。

- [ ] **Step 1: 写 `Brand.vue`**

方块 Logo（tone 决定底色：shop 朱红、admin 蓝）+ 名称 + 可选副标题，结构 `a.brand`，不跳转。

- [ ] **Step 2: 写 `ShopShell.vue`**

结构按设计文档 §4.1：utility bar（左侧「自营正品 · 满 ¥99 包邮」，右侧「我的订单 · 客服 · 用户名 · 退出登录」）、sticky 品牌头（Brand + 搜索框 + 购物车按钮 `aria-label="购物车"`，角标显示 `cartCount`）、分类导航（`全部分类` 高亮 + 6 个品类）、`<slot />`、页脚四列。搜索框不接后端，输入无副作用。

- [ ] **Step 3: ShopScreen 包壳**

在 `<template>` 外层包 `<ShopShell :session="session" :cart-count="items.length" @open-cart="cartOpen = true" @sign-out="signOut">`；`defineProps<{ session: Session; signOut: () => Promise<void> }>()`。

- [ ] **Step 4: 跑商城用例**

Run: `... playwright test tests/browser/trade.spec.cjs --workers=1`
Expected: 3 例 PASS（旧表单内容仍在壳内）。

- [ ] **Step 5: 提交**

```bash
git add frontend/shared/ui/Brand.vue frontend/shop/ShopShell.vue frontend/shop/ShopScreen.vue
git commit -m "feat(shop): add storefront shell"
```

---

### Task 4: 商品卡、购物车抽屉与结算区

**Files:**
- Create: `frontend/shop/ProductCard.vue`, `frontend/shared/ui/CartDrawer.vue`, `frontend/shared/ui/StatusPill.vue`
- Modify: `frontend/shop/ShopScreen.vue`
- Test: `frontend/tests/browser/shop-cart.spec.cjs`（新建）

**Interfaces:**
- `ProductCard` props: `{ sku: Sku; quantity: number; disabled: boolean }`；emits: `update:quantity(number)`、`add`。
- `CartDrawer` props: `{ open: boolean; lines: Array<{ skuId: number; name: string; unitPrice: number; quantity: number; available: number }>; total: number }`；emits: `close`、`update`（`{ skuId, quantity }`）、`checkout`；根节点 `role="dialog" aria-label="购物车"`。
- `StatusPill` props: `{ tone: 'ok' | 'warn' | 'err' | 'info' }`，slot 文案。

- [ ] **Step 1: 写购物车 e2e（先失败）**

`shop-cart.spec.cjs`：登录 customer-a → 点 `button[name="棉麻收纳篮 加入购物车"]` → 断言 `dialog[name=购物车]` 可见且含「棉麻收纳篮」→ 从页面 `合计 ¥X` 解析出 X → 点抽屉内 `+` 一次 → 断言合计变为 2X → 按 Esc → dialog 不可见。不要假设单价是 318（318 是两件 SKU 的组合金额）。
Run: `... playwright test tests/browser/shop-cart.spec.cjs --workers=1`
Expected: FAIL（按钮/抽屉尚不存在）。

- [ ] **Step 2: 写 `ProductCard.vue`**

货架卡：插画区（CSS 渐变 + 内联 SVG 线稿，按 `skuId % 4` 选 4 种图形）、标签（限时直降/新品，取 `skuId % 3`）、名称、`{{ categoryName }} · {{ skuCode }}`、价格 + 可售、数量控件、`加入购物车` 按钮（`aria-label="\`${sku.name} 加入购物车\`"`）。数量控件必须是 `<input type="number" min="0" :max="sku.availableQuantity" :aria-label="`${sku.name} 数量`">`——trade.spec 依赖该名称。

- [ ] **Step 3: 写 `CartDrawer.vue`**

右侧固定抽屉 `min(396px, 92vw)`；`open` 时 `document.addEventListener('keydown', esc)`；打开时 focus 到关闭按钮，关闭后 `emit('close')` 并把焦点还给触发按钮（由 ShopScreen 用 `ref` 处理）。行内 `-`/`+` 调 `update`，`去结算` 发 `checkout`。

- [ ] **Step 4: ShopScreen 换成网格 + 抽屉 + 结算卡**

删除 `<fieldset class="catalog">`，改为 `section[aria-label="选购商品"]` 内 `.product-grid` + `ProductCard`；保留地址 `fieldset`（label 仍是 收货人/联系电话/详细地址）、`合计` 行与 `提交订单` 按钮。`cartOpen`、`addToCart(sku)`（数量 +1 并打开抽屉）、`checkout()`（关闭抽屉并 `scrollIntoView` 到结算卡）。

- [ ] **Step 5: 跑新用例与既有商城用例**

Run: `... playwright test tests/browser/shop-cart.spec.cjs tests/browser/trade.spec.cjs --workers=1`
Expected: 4 例 PASS。

- [ ] **Step 6: 提交**

```bash
git add frontend/shop/ProductCard.vue frontend/shared/ui/CartDrawer.vue frontend/shared/ui/StatusPill.vue frontend/shop/ShopScreen.vue frontend/tests/browser/shop-cart.spec.cjs
git commit -m "feat(shop): product grid, cart drawer and checkout card"
```

---

### Task 5: 订单区、加载与空状态

**Files:**
- Modify: `frontend/shop/ShopScreen.vue`

**Interfaces:**
- 保持 `region 我的订单`、订单号按钮、`region 订单详情` 与全部状态操作按钮。

- [ ] **Step 1: 重排订单区**

左列订单卡片（订单号 + 状态 pill + 金额 + 时间），点击仍调 `openOrder`；详情卡用 `OrderInfo` 原样渲染，操作按钮组按状态放置。空态文案「还没有订单，去挑一件喜欢的吧」；加载态用 2 个骨架卡。

- [ ] **Step 2: 跑 SHOP-05–07**

Run: `... playwright test tests/browser/trade.spec.cjs -g "SHOP-05" --workers=1`
Expected: PASS（含管理端发货、确认收货、退款全链路）。

- [ ] **Step 3: 提交**

```bash
git add frontend/shop/ShopScreen.vue
git commit -m "feat(shop): orders panel and states"
```

---

### Task 6: 管理端骨架 AdminShell

**Files:**
- Create: `frontend/admin/AdminShell.vue`
- Modify: `frontend/admin/AdminScreen.vue`

**Interfaces:**
- `AdminShell` props: `{ session: Session; role: string; active: string; crumb: string }`；emits: `navigate(key)`、`sign-out`；默认 slot 渲染面板。
- `AdminScreen` 保持 prop `{ role: string; session: Session; signOut: () => Promise<void> }`，`active` 联合类型不变。

- [ ] **Step 1: 写 `AdminShell.vue`**

rail 232px 深色：Brand(tone=admin)、分组标题「经营」、4 个按钮（文本必须恰好是 `订单履约`、`经营看板`、`知识与规则`、`经营问数`；`知识与规则` 仅 `role === 'ADMIN'` 渲染）、「系统」组 `系统设置`（disabled）、底部用户名 + 角色 + `退出登录`。顶栏：面包屑 `工作台 / {{ crumb }}`、装饰搜索框、日期 chip、通知、头像。

- [ ] **Step 2: AdminScreen 接入**

`<AdminShell :session="session" :role="role" :active="active" :crumb="CRUMBS[active]" @navigate="active = $event" @sign-out="signOut">` 包住现有面板分支，`active` 类型与 `openAgent` 逻辑不变。

- [ ] **Step 3: 跑导航相关用例**

Run: `... playwright test tests/browser/analytics.spec.cjs tests/browser/agent.spec.cjs --workers=1`
Expected: PASS（含运营身份看不到「知识与规则」的用例）。

- [ ] **Step 4: 提交**

```bash
git add frontend/admin/AdminShell.vue frontend/admin/AdminScreen.vue
git commit -m "feat(admin): add workbench shell with rail navigation"
```

---

### Task 7: 经营看板工作台

**Files:**
- Modify: `frontend/admin/AnalyticsScreen.vue`, `frontend/admin/AnalyticsChart.vue`

**Interfaces:**
- 保持 `region 经营指标/日趋势/品类排行/商品排行/交易明细`、`img[name=实付金额日趋势]`、按钮 `查询`、`带当前条件问数`、`查看实付明细`、`重新加载筛选项`、`combobox name=/^品类/`、文本 `规则版本 V1`。

- [ ] **Step 1: 页头 + 筛选条**

标题行（`数据截至 … · 生效版本 … · 口径 …`）、右侧 `导出`（占位）与 `经营问数`；筛选控件放在一张白卡内横排，标签沿用现有 `<label>` 文案。

- [ ] **Step 2: KPI + 图表 + 口径卡**

4 张 KPI 卡（金额/订单/销量/退款），数值 `.num`；图表卡左、口径卡右（两条 `当前口径` 规则弱化列表）；图表柱色用 `--accent`，坐标轴文字 11px 灰。

- [ ] **Step 3: 明细表**

沿用 `table` 结构与「查看实付明细」按钮；`region 交易明细` 保留。

- [ ] **Step 4: 跑 analytics.spec**

Run: `... playwright test tests/browser/analytics.spec.cjs --workers=1`
Expected: 3 例 PASS。

- [ ] **Step 5: 提交**

```bash
git add frontend/admin/AnalyticsScreen.vue frontend/admin/AnalyticsChart.vue
git commit -m "feat(admin): dashboard workbench layout"
```

---

### Task 8: 履约工作台

**Files:**
- Modify: `frontend/admin/FulfillmentScreen.vue`

**Interfaces:**
- 保持 `region 履约订单`、`region 履约详情`、订单号按钮、`承运商/运单号/审核说明` label、`确认发货/批准退款/模拟退款` 按钮。

- [ ] **Step 1: 左右分栏**

左：待处理订单表格（订单号、收件人、金额、状态 pill、时间），订单号仍是按钮并触发原 `open`；右：详情卡，表单字段与按钮原样保留，状态文本不变。

- [ ] **Step 2: 跑 SHOP-05–07 的管理端链路**

Run: `... playwright test tests/browser/trade.spec.cjs -g "SHOP-05" --workers=1`
Expected: PASS。

- [ ] **Step 3: 提交**

```bash
git add frontend/admin/FulfillmentScreen.vue
git commit -m "feat(admin): fulfillment workbench"
```

---

### Task 9: 知识与规则工作台

**Files:**
- Modify: `frontend/admin/KnowledgeScreen.vue`

**Interfaces:**
- 保持 `region 知识条目/指标规则/候选构建/试算结果`、按钮 `新建草稿/保存知识/保存指标规则/新增指标/校验规则/对比试算/构建候选索引/重试构建/发布生效`、`combobox name=/^知识类型/`。

- [ ] **Step 1: 三栏布局**

左「草稿与候选」列表（当前生效徽标、未发布、activationError）；中编辑区（知识条目、指标规则表单按现有字段）；右「发布检查」步骤卡（索引就绪 / 检索可见 / 代表性问法 / 口径对账）+ 校验/构建/发布按钮，构建列表与重试留在中栏下方。

- [ ] **Step 2: 状态与错误展示**

构建 FAILED 显示 `activationError` 或 `error`；`已生效` 显示 `发布于 …· activatedBy`；按钮 disabled 逻辑不变。

- [ ] **Step 3: 跑知识相关 spec**

Run: `... playwright test tests/browser/knowledge.spec.cjs tests/browser/release.spec.cjs --workers=1`
Expected: PASS（含运营身份隐藏入口、发布生效与历史答案）。

- [ ] **Step 4: 提交**

```bash
git add frontend/admin/KnowledgeScreen.vue
git commit -m "feat(admin): knowledge workbench layout"
```

---

### Task 10: 经营问数工作台

**Files:**
- Modify: `frontend/admin/AgentScreen.vue`

**Interfaces:**
- 保持 `article.turn`、`[data-turn-id]`、`region 本轮授权明细`、按钮 `发送问题`、`按原条件重试`、`查看本轮授权明细`、`.conditions` 摘要、`新建空白会话`。

- [ ] **Step 1: 对话布局**

页头（标题 + `新建空白会话`）、消息区（用户右侧气泡、AI 左侧气泡 + 证据 chip + 条件摘要）、建议问题 chip、底部 composer（textarea + `发送问题`）。

- [ ] **Step 2: 跑 agent.spec**

Run: `... playwright test tests/browser/agent.spec.cjs --workers=1`
Expected: PASS（含失败重试、授权明细、看板带入条件）。

- [ ] **Step 3: 提交**

```bash
git add frontend/admin/AgentScreen.vue
git commit -m "feat(admin): agent chat workbench"
```

---

### Task 11: 响应式、全量回归与验收记录

**Files:**
- Modify: `frontend/shop/ShopShell.vue`, `frontend/admin/AdminShell.vue`（断点样式）
- Create: `docs/ui-redesign-validation.md`

- [ ] **Step 1: 断点**

商城：≥1200 四列、900–1200 三列、<900 两列且分类栏横向滚动。管理端：≥1200 rail 232px；<1200 折叠 64px 图标栏（tooltip 用 `title`）；<900 顶部横向导航。

- [ ] **Step 2: 全量回归**

Run: `pnpm --dir frontend test`
Expected: 4/4 PASS。
Run: `pnpm --dir frontend build`
Expected: 两次 build 成功。
Run: 全量 Playwright（见 Global Constraints）
Expected: 14 例 PASS（原 13 + `shop-cart.spec.cjs`）。

- [ ] **Step 3: 写验收记录**

`docs/ui-redesign-validation.md`：命令、结果、1440/1180 截图路径（`demo/redesign/screens/`）、未覆盖项（真实搜索、优惠券）。

- [ ] **Step 4: 提交**

```bash
git add frontend/shop/ShopShell.vue frontend/admin/AdminShell.vue docs/ui-redesign-validation.md
git commit -m "style(ui): responsive polish and validation notes"
```
