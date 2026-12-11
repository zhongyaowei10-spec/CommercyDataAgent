# 商城与管理端界面改版验收记录

日期：2026-12-11
范围：`frontend/shop`（用户端传统电商形态）与 `frontend/admin`（管理端工作台形态），方案 A —— 保留 `/shop/`、`/admin/` 双入口与既有路由、权限和接口契约。
设计文档：`docs/superpowers/specs/2026-12-11-storefront-workbench-redesign-design.md`
实现计划：`docs/superpowers/plans/2026-12-11-storefront-workbench-redesign.md`

## 命令与结果

| 验证 | 命令 | 结果 |
| --- | --- | --- |
| 前端单元测试 | `pnpm --dir frontend test` | 2 suites / 4 tests 通过 |
| 双入口构建 | `pnpm --dir frontend build` | shop、admin 均构建成功 |
| 浏览器全量回归 | `COMMERCE_TEST_URL=http://127.0.0.1:18090 COMMERCE_TEST_PROJECT=commerce-dataagent-task5-test COMMERCE_BROWSER_CHANNEL=chrome pnpm --dir frontend exec playwright test tests/browser --workers=1` | 14 / 14 通过 |

Playwright 覆盖：交易（SHOP-01/02/05–07）、购物车（SHOP-03）、看板（MET-01/02/04/07、筛选失败重试）、知识维护与候选索引、发布生效（E2E-01、E2E-02/6.3）、问数（AGT-01…10、AUTH-03）。

## 视觉验收

截图位于 `demo/redesign/screens2/`（工作区临时产物，不入库）：

- `w1440-shop.png`、`w1440-admin.png`：1440 宽，商城双列（商品区 + 订单区，商品卡 260px），管理端 232px 深色 rail。
- `w1180-shop.png`、`w1180-admin.png`：1180 宽，管理端 rail 折叠为 64px 图标栏（`title` 提示）。
- `w820-shop.png`、`w820-admin.png`：820 宽，商城单列、商品三列网格；管理端顶部横向导航。
- `shop-cart.png`、`know.png`、`agent.png`：购物车抽屉、知识三栏、问数对话。

断点：

- 商城：≥1280 商品区与订单区并排、商品卡 220–260px；<1280 单列；<900 品牌头折行、搜索独占一行、分类栏横向滚动；<640 商品两列。
- 管理端：≥1200 固定 232px rail；900–1200 折叠 64px 图标栏；<900 顶部横向导航，日期 chip 隐藏。

## 未覆盖与已知限制

- 顶部搜索为视觉占位，未接真实检索接口。
- 未实现优惠券、收藏、客服会话等演示性入口，链接指向页内锚点。
- 移动端仅做布局验证，未跑移动端浏览器用例。
- 浏览器用例依赖 18090 预览环境；修改 Vue 后需重跑 `scripts/ui-preview.ps1`（内含 build、打包、重启与健康检查，JVM 以 `-Duser.timezone=UTC` 运行以匹配 MySQL 容器时区）。
- 共享测试库会被历史用例数据污染，库存或 ¥318 断言异常时先重建 `commerce` 库并重启应用。
