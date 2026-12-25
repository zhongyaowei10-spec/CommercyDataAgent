# simplify-product-image-model 交付核验（2026-12-25）

分支：main · 执行方式：当前主智能体顺序执行并按 AGENTS.md 自查 · 前置归档：`2026-12-25-complete-storefront-purchase-flow`（先同步主规格，再实施本变更）。

## 实施结果

16/16 任务完成并勾选；`openspec validate simplify-product-image-model --strict` 与 `add-agent-observability --strict` 均通过。

| 组 | 交付 |
| --- | --- |
| 1 | 只读预检 `ProductImageMigrationPreflightService` 与基线/异常夹具；`V021` 扩展迁移（回填 `products.primary_asset_id`、`media_assets.product_id/position/bound_at`，复合可延迟外键、归属外键、位置唯一与生命周期约束）；`V022` 收缩迁移；`scripts/product-image-reverse.py`；`scripts/product-image-migration.ps1` 阶段化维护窗口入口与部署文档 |
| 2 | `ProductMediaService` 锁商品→按 ID 升序锁新旧并集→整体解绑重绑→从主图 ID 计算 `primary`→保留/更新/清空 `bound_at`；`CatalogMapper`、`BusinessMapper` 与 `MediaReadService` 全改新结构；图片与目录文档同步 |
| 3 | 登录商城按商品卡片展示主图、分类、起售价（标「起」）与可售状态；详情按需加载规格并明确购买数量、售罄禁用、打开新商品清空旧规格；浏览器用例与购买说明更新 |
| 4 | 版本化媒体备份恢复工具（记录 migrationVersion、旧备份隔离恢复开关）；空库初始化与重复初始化真实 PG 验证；维护窗口 9 阶段切换与两阶段故障恢复演练 9/9 PASS |

## 验证命令与结果

- `COMMERCE_PG_MEDIA_IT=true COMMERCE_PG_CATALOG_IT=true ./backend/mvnw.cmd -o -f backend/pom.xml test`：**587 项，0 失败 0 错误，158 跳过**（其他非本组门控未开）。
- `pnpm --dir frontend test`：**13 套 54 项通过**；`pnpm --dir frontend build` 成功。
- Playwright：`playwright.catalog.config.cjs` **6/6 通过**（含新增「按商品卡片渲染、推荐轮播与详情多图兼容」）；`playwright.full-purchase.config.cjs` **1/1 通过**，历史证据文件已保留。
- 脚本测试：`test_product_image_migration.py`、`test_storefront_media_backup.py`、`test_product_image_initialization.py`（真实 PG）、`test_product_image_migration_entry.ps1` 全部通过。
- 真实 PG 演练：`scripts/rehearse-product-image-cutover.py` 9/9 PASS，见 `reports/2026-12-25-product-image-cutover-rehearsal.md` 与 `.json`。
- `git diff --check` 通过；主智能体 L4 Java 自查完成（复合外键/锁序/位置交换/权限与清理竞争/逐条迁移一致性/备份版本与放量后回退）。

## 未验证与部署边界

- 未对生产实例执行切换；正式部署仍须按 [部署文档](../../postgresql-deployment.md) 在停写维护窗口以 `commerce_migrator` 按 `V021` → 停写只读验证 → `V022` 顺序执行，并保留配套数据库与图片备份。
- `V022` 完成后旧应用与旧备份工具不能直接运行；放量后回退须先停写并保存故障时新结构副本，再用 `scripts/product-image-reverse.py` 在隔离目标反向转换，禁止用维护前快照覆盖新增交易。
- 浏览器验收使用隔离 PG 的最终结构库与本地演示图片目录，未跑其他门控的真实 PG 测试。
