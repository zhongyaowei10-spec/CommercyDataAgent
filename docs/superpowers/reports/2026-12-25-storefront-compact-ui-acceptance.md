# 商城紧凑卡片与弹窗改造验收

根据已确认的第五版原型直接修改商城前端，遵守根目录 AGENTS.md；本次未创建 OpenSpec 提案或实施计划，主智能体自行开发、测试和检查。

## 已实现

- 商城全宽布局、紧凑商品卡片，图片约 180px，底部仅名称和价格。卡片按商品展示；点击图片和信息区打开详情。
- 价格右侧加号打开真实 SKU 规格弹窗，包括多规格和售罄状态；确认添加一件，取消不添加，不弹添加数量提示。加购成功后关闭规格弹窗，购物车总件数同步更新；失败保留弹窗并显示原业务错误。
- 保留独立购物车抽屉的选择、数量调整、删除、变价及失效提示。结算、订单、地址、账户按需打开模态窗口；下单成功自动进入订单窗口，继续支持模拟支付、关闭、履约、收货和整单退款。
- 保留本人地址维护、默认地址、昵称与密码修改、重新登录、分页筛选和本周推荐。游客卡片使用相同紧凑样式，仍须登录后购买。
- 新增 ShopModal，原生 dialog 提供模态焦点与 Esc/遮罩关闭；提交期间禁止关闭。以 CSS 根据实际打开状态锁定滚动，避免弹窗切换后遗留锁定。

## 验证环境与结果

隔离 Compose 项目 `commerce-shop-ui-test`，PG 端口 5545、后端 18095；20 个迁移初始化独立空库。使用现有后端镜像（本次无 Java/API 变更），本轮构建的真实 shop/admin 资源通过本机测试入口 18880 连接隔离后端；未使用假接口替代交易流程，也未在日常 commerce-dataagent 主库创建验收交易。

- `pnpm --dir frontend build`：商城与后台构建通过。
- `pnpm --dir frontend test -- --runTestsByPath tests/unit/cart-client.test.ts tests/unit/checkout-client.test.ts tests/unit/storefront-client.test.ts tests/unit/customer-client.test.ts`：4 套、7 项通过。
- Playwright + 本机 Edge：16 项相关真实浏览器用例通过。目录 5 项（游客、真实公开接口、搜索分类、多规格及紧凑 UI），变价确认 1 项，顾客账户 4 项，购物车 2 项，交易边界 3 项，完整购买对账 1 项。旧用例按新入口调整，登录后等待会话完成再进行接口准备；没有删除原验收断言来掩盖业务失败。
- 完整流程：两种 SKU 下单 ¥318，模拟支付、后台发货、顾客收货；独立 ¥318 订单整单退款。经营对账实付增量 ¥636 / 2 单 / 6 件，退款 ¥318；该用例库存从 20/20 最终为 18/19。后续独立交易测试会继续改变测试库库存，这些数字是完整购买用例当时的结果。
- UI 检查：规格取消无写入、确认加一、初始个人信息隐藏、320/390/768/1440 宽度无横向溢出，弹窗关闭后滚动恢复。正式页面截图在 `docs/screenshots/storefront-compact-desktop.png`、`storefront-spec-picker.png`、`storefront-compact-mobile.png`。
- 本轮自查：接口、购物车修订号、串行写入、结算幂等键、价格确认及库存错误处理继续复用；后端代码、数据库结构与角色权限未改动。未执行无关 Java/RAG 测试。

## 交付与部署

本轮修改正式商城源码和相关浏览器用例，未提交 Git，未重建或替换正在运行的 commerce-dataagent 应用。实际部署须按 README 中前后端一起更新的流程重新打包并重建 app。验收后停止本轮独立应用、PG 与测试静态入口，专属测试卷保留供复核。

## 当前 Docker 环境部署验证（2026-12-25）

已完成前后端重新打包与实际部署，上文“尚未部署”是改造验收时的历史状态。本次使用 JDK 21，执行前端 build、后端 clean package、Compose build app，再以 `up -d --no-deps --wait app` 更新应用。

- `commerce-dataagent` 的 app / PostgreSQL 均为 healthy，`GET /api/health` 返回 200。
- PostgreSQL 容器 ID 未变，应用仍挂载原 `media-data` / `log-data` 卷，数据库沿用原卷；没有执行初始化或迁移。
- 部署前后核对：商品 14、SKU 20、订单 26、图片资产 16、成功迁移 20；这些记录数量一致，媒体目录全部文件路径及 SHA-256 一致。
- 当前实际商城浏览器检查通过：登录、首屏 12 张商品卡片（180px）、12 张图片均 HTTP 200、商品详情、规格选择及取消、购物车计数与抽屉、订单/地址/账户弹窗、390px 手机布局、无 JavaScript 页面错误；后台管理员登录正常。
- 本次主环境页面检查没有写购物车或创建订单；完整交易测试沿用上一节隔离环境的结果。
- 已保留部署前镜像本地标签供回退，标签与部署前后核验记录位于忽略目录 `.superpowers/shop-deploy-*`。本次新镜像 ID 为 `sha256:3e30d2a6f1d8e2edc46ae9c93b43fce52839e59e1292d99698369e40b079414e`。
- Agent 可选状态仍为 pgvector `NOT_PREPARED`、知识 `NOT_INDEXED`、Worker `DISABLED`；本次没有初始化 Agent 索引或启动 Worker。
