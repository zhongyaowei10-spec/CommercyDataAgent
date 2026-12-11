# 商城与管理后台界面改版设计（方案 A）

日期：2026-12-11
状态：已确认方向（用户选择方案 A：保留 `/shop/`、`/admin/` 双入口）
Demo：`demo/redesign/index.html`（静态视觉 spike，假数据）

## 1. 背景与目标

现有前端是功能验证型界面：商城只有数量输入框、地址表单和订单列表；管理端是 4 个文字按钮切换的白底页面。业务能力（下单、履约、看板、知识发布、经营问数）都已可用，问题在观感与信息组织，不在功能。

目标：

- 用户端成为**传统电商货架**：有品牌感、商品可浏览、有购物车与结算路径，同时保留现有全部下单/支付/退款/收货操作。
- 管理端成为**数据工作台**：深色导航 + 顶栏 + 指标卡 + 图表/表格，信息密度高、可扫读。
- 不改后端接口、不改路由与权限模型、不改同源静态资源策略。
- 现有 13 个 Playwright 用例保持通过（必要时只增加断言，不改选择器契约）。

## 2. 非目标

- 不做真实商品图、搜索、推荐、优惠券、库存占用等新业务。
- 不引入组件库（Element Plus 保持未使用状态）、不引入 CSS 框架、不做暗色模式切换。
- 不合并双入口、不改 `vite.config.mts` 的 root/base。
- 不改变任何业务文案的语义（金额、状态名、按钮名保持测试契约）。

## 3. 视觉语言

### 3.1 设计变量（`shared/ui/tokens.css`）

```css
:root {
  --font-sans: "Microsoft YaHei", "PingFang SC", system-ui, -apple-system, sans-serif;
  --radius-sm: 8px;  --radius-md: 12px;  --radius-lg: 16px;
  --space-1: 4px; --space-2: 8px; --space-3: 12px; --space-4: 16px;
  --space-5: 24px; --space-6: 32px; --space-7: 48px;
  --shadow-card: 0 1px 2px rgba(16, 24, 40, .04), 0 8px 24px rgba(16, 24, 40, .06);
}
.theme-shop {
  --bg: #f6f2ec; --surface: #fff; --ink: #221c17; --muted: #7c6f63;
  --line: #e9e0d4; --accent: #d9482b; --accent-ink: #fff; --accent-soft: #fbe9e3;
  --ok: #2f7d4f; --warn: #b4720f; --err: #b3372a;
}
.theme-admin {
  --bg: #eef1f5; --surface: #fff; --ink: #16202c; --muted: #6b7789;
  --line: #e2e8f0; --accent: #2f6df6; --accent-ink: #fff; --accent-soft: #eaf0ff;
  --rail: #10161f; --rail-ink: #c8d2df; --rail-on: #1d2a3d;
  --ok: #12a05f; --warn: #c47a12; --err: #d0453b;
}
```

### 3.2 排版

- 用户端：标题用较粗字重（700），价格用 `font-variant-numeric: tabular-nums`；正文 13–14px，货架标题 22–28px。
- 管理端：页面标题 22px/700；KPI 数值 30–32px/700；表头 11.5px、字距 .04em、大写风格不适用中文，仅用颜色弱化；表格行 13px。
- 全局 `box-sizing: border-box`，`body { margin: 0 }`，字体变量统一。

### 3.3 形状与层次

- 用户端：白卡片、14px 圆角、无重边框；主图区用暖色渐变 + 手绘线稿风插画（CSS/SVG，不使用外部图片）。
- 管理端：白卡片 12px 圆角、1px 冷灰边框、极浅阴影；深色 rail 与浅色内容区对比。
- 状态色只用于 pill / 圆点 / 趋势数字，不与强调色混用。

## 4. 用户端（`/shop/`）

### 4.1 结构

```
ShopShell
├─ UtilityBar：自营正品 · 满 ¥99 包邮 | 我的订单 · 客服 · 用户名 · 退出登录
├─ BrandHeader：Logo「橙意集市」+ 搜索框（装饰，不接后端）+ 购物车按钮（角标）
├─ CategoryNav：全部分类 · 家居生活 · 数码影音 · 服饰箱包 · 食品生鲜 · 美妆个护 · 运动户外
├─ <slot> 页面主体
└─ Footer：品牌简介 · 购物指南 · 售后服务 · 关于我们
```

页面主体（`ShopScreen`）：

```
HeroBanner（主图横幅 + 立即选购/领券按钮，滚动到商品区）
CatalogSection  aria-label="选购商品"
├─ 商品网格：ProductCard（名称、品类、SKU、可售、价格、数量步进、加入购物车）
└─ 结算区：地址表单 + 合计 + 提交订单
OrdersSection  aria-label="我的订单"
└─ 订单卡片列表 + 订单详情卡片（OrderInfo + 状态操作）
CartDrawer（右侧抽屉，仅前端购物车；提交订单仍走原表单）
```

### 4.2 购物车与结算的关系

- 购物车是**纯前端暂存**：加购写入 `quantities`，抽屉里改数量同步表单输入；「去结算」关闭抽屉并滚动到结算区。
- 最终提交仍由原 `submitOrder()` 发起，地址必填、售罄 409 处理、库存不足提示保持现状。
- 每个商品的数量输入必须仍是 `role=spinbutton`，accessible name 为「`${sku.name} 数量`」——现有 trade.spec 依赖它。

### 4.3 登录态

`AccessScreen` 未登录时渲染品牌化登录卡（用户端暖白背景 + 朱红主按钮；管理端冷灰背景 + 蓝主按钮），登录后**不再包一层白卡片**，直接把 slot 全宽渲染给 shell。

### 4.4 状态

- 加载：骨架屏替换商品网格（8 个占位卡）。
- 空：商品为空显示「暂无可售商品」；订单为空显示「还没有订单，去挑一件喜欢的吧」。
- 错误：`role=alert` 红色条，保留原文案（如「库存不足」）。

## 5. 管理端（`/admin/`）

### 5.1 结构

```
AdminShell
├─ Rail（232px）：Logo「橙意 · 工作台」
│  ├─ 经营：订单履约 / 经营看板 / 知识与规则（仅 ADMIN）/ 经营问数
│  ├─ 系统：系统设置（禁用态，占位）
│  └─ 底部：头像 + 用户名 + 角色 · 退出登录
├─ Main
│  ├─ Topbar：面包屑「工作台 / <当前页>」+ 搜索框（装饰）+ 日期 chip + 通知 + 头像
│  └─ <slot>
```

`AdminScreen` 只负责当前面板状态与 rail 高亮/面包屑同步；面板组件保留现有 `aria-label` 区域名。

### 5.2 经营看板（`AnalyticsScreen`）

- 页头：标题 +「数据截至 … · 生效版本 V1 · 口径 …」+ 导出/经营问数按钮。
- 筛选行：指标、粒度、日期区间、品类等现有控件（保留 `combobox` 名称），查询按钮。
- KPI 行：4 张卡（金额、订单、销量、退款），数值 tabular-nums，附环比文案。
- 图表行：左「实付金额日趋势」柱状图（`role=img` 名称不变），右「当前口径」规则卡。
- 明细：交易明细表格，保留「查看实付明细」「region 交易明细」。

### 5.3 订单履约（`FulfillmentScreen`）

- 左：待处理订单表格（订单号、客户/收件人、商品、金额、状态、时间），保留 `region 履约订单` 与订单号按钮。
- 右：履约详情卡（`region 履约详情`），承运商/运单号/审核说明/退款原因等表单与操作按钮原样保留。

### 5.4 知识与规则（`KnowledgeScreen`）

- 页头 + 新建草稿。
- 三栏工作台：左「草稿与候选」列表（当前生效徽标、未发布、校验失败原因）；中「知识条目 / 指标规则」编辑区；右「发布检查」步骤（索引就绪 / 检索可见 / 代表性问法 / 口径对账）+ 校验/构建/发布按钮。
- 候选构建状态、重试、发布生效按钮沿用 6.1 的接口与文案；`region 知识条目`、`region 指标规则`、`region 候选构建`、`region 试算结果` 名称不变。

### 5.5 经营问数（`AgentScreen`）

- 单列对话工作台：页头（新建会话）、消息区（角色气泡 + 证据 chip + 条件摘要）、建议问题 chip、底部 composer。
- 保留 `article.turn`、`data-turn-id`、`region 本轮授权明细`、按钮「发送问题」「按原条件重试」「查看本轮授权明细」等契约。

## 6. 共享 UI（`shared/ui/`）

只抽出真正复用的部分，不建组件库：

| 文件 | 职责 |
| --- | --- |
| `tokens.css` | 设计变量、reset、`.num`/`.muted`/`.pill` 等少量工具类 |
| `Brand.vue` | Logo 方块 + 名称 + 副标题（props: `name`、`sub`、`tone: 'shop' \| 'admin'`） |
| `StatusPill.vue` | 状态 pill（props: `tone: 'ok' \| 'warn' \| 'err' \| 'info'`，slot 文案） |
| `CartDrawer.vue` | 用户端购物车抽屉（props: `open`、`lines`、`total`；emits: `close`、`update`、`checkout`） |

其余样式写在组件 scoped style 中，避免过度抽象。

## 7. 测试与可访问性契约（不可破坏）

| 入口 | 契约 |
| --- | --- |
| 登录 | `getByLabel('用户名')`、`getByLabel('密码')`、`button[name=登录]` |
| 商城 | spinbutton `「<SKU 名> 数量」`；`button[name=提交订单]`；`text=合计 ¥258.00`；`region 订单详情`、`region 我的订单`、`button[name=模拟支付/关闭订单/确认收货/申请整单退款]`；`getByLabel('收货人'/'联系电话'/'详细地址'/'退款申请原因')` |
| 管理端导航 | `button[name=订单履约/经营看板/知识与规则/经营问数]`（`知识与规则` 仅 ADMIN 渲染） |
| 看板 | `region 经营指标/日趋势/品类排行/商品排行/交易明细`；`button[name=查询/带当前条件问数/查看实付明细/重新加载筛选项]`；`combobox name=/^品类/`；`text=规则版本 V1`；`img[name=实付金额日趋势]` |
| 履约 | `region 履约订单/履约详情`；`button[name=<订单号>]`、`确认发货`、`批准退款`、`模拟退款`；`getByLabel('承运商'/'运单号'/'审核说明')` |
| 知识 | `region 知识条目/指标规则/候选构建/试算结果`；`button[name=新建草稿/保存知识/保存指标规则/新增指标/校验规则/对比试算/构建候选索引/重试构建/发布生效]`；`combobox name=/^知识类型/` |
| 问数 | `article.turn`、`[data-turn-id]`、`button[name=发送问题/按原条件重试/查看本轮授权明细]`、`region 本轮授权明细`、`.conditions` |

## 8. 响应式

- 用户端：≥1200px 四列商品；900–1200 三列；<900 两列，分类侧栏收起为横向滚动条。
- 管理端：≥1200px rail 232px；<1200px rail 收起为 64px 图标栏（tooltip 显示名称）；<900px 顶部横向导航。
- 抽屉宽度 `min(396px, 92vw)`。

## 9. 验收

1. `pnpm --dir frontend test`、`pnpm --dir frontend build` 两端构建通过。
2. 全量 Playwright 13 例通过（不修改既有选择器）。
3. 视觉：1440 与 1180 宽度下无重叠/溢出；购物车、发布检查、问数三处交互可用。
4. 键盘可达：抽屉可 Esc 关闭，焦点在打开时进入抽屉、关闭后回到触发按钮。
