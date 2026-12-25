# 商品图片模型维护窗口切换与恢复演练（2026-12-25）

对应 `simplify-product-image-model` 4.3，机器可读证据见 `2026-12-25-product-image-cutover-rehearsal.json`。演练仅使用隔离 PostgreSQL 容器 `commerce-image-migration-pg` 内新建的 `commerce_image_cutover_*` 库与临时图片目录，未触及运行实例、其他项目服务或评测固定账本。

## 目标与前后核对

- 目标身份：`commerce_image_cutover_1798190665`，应用版本对齐 `V022`，迁移身份 `commerce_migrator`，主库 schema `commerce`。
- 基线：Flyway `020`（含 V004 基础种子与 V020 演示图片），三图非连续位置 0/3/7、主图 9102、订单 9601、商品 1 修订号 12，配套数据库 dump 与图片摘要清单。

## 阶段结果（9/9 PASS）

| 阶段 | 结果 | 关键核对 |
| --- | --- | --- |
| baseline | PASS | version=020, assets=7, orders=3, links=4 |
| paired-backup | PASS | manifest.migrationVersion=020，4 个图片文件摘要 |
| preflight-missing-file | PASS | 删除 9102.png 后报告 `MISSING_FILE:asset=9102`，数据零修改 |
| expand-constraint-failure-atomic | PASS | 注入 `READY_UNBOUND` 与绑定矛盾，V021 回滚，版本仍 020 |
| expand-v021 | PASS | 4 条绑定逐条回填一致，商品 1 主图仍为 9102 |
| read-only-verification-gate | PASS | 主图缺失时停止，不执行收缩 |
| contract-v022 | PASS | `product_media` 不存在、`products.image_url` 列数为 0 |
| restore-old-backup | PASS | 维护前备份恢复到独立库，旧表与 4 条关联可按旧程序读取 |
| post-release-reverse | PASS | 放量后新增订单 9602、新图 9104、主图切换与修订号 13 全部保留；维护前快照未覆盖新增交易 |

## 放量条件与恢复边界

1. 扩展目标固定在 `V021`，维护入口 `scripts/product-image-migration.ps1` 不会自动继续 `V022`；目标项目、库、卷或活动写入不符时停止。
2. 收缩前必须用停写只读接口验证主图、图库、分类可见性与旧 URL；验证失败保持 `V021`，不执行 `V022`。
3. 收缩后旧应用与旧工具无法启动；正式放量前确认健康检查与只读冒烟，再开放写入。
4. 开放写入后故障先停写并保存故障时新结构数据库与图片副本；前向修复优先，确需回退时在隔离目标用 `scripts/product-image-reverse.py --execute` 反向转换并核对新增订单、图片与修订号，失败继续保持停写，禁止用维护前快照直接覆盖新增业务。
