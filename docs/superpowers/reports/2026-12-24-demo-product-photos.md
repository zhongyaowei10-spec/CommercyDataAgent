# 演示商品实拍图补齐验收

范围：complete-storefront-purchase-flow 3.5，由主智能体顺序实施和自查。

- 在线检索 Pexels 家居收纳篮和数码 USB-C 线实拍样图，下载到 demo/media；manifest.json 记录来源、作者、品类和 SHA256。
- 现有 ProductCard、GuestCatalog 与详情已使用 img 和公开目录返回 URL；ShopShell 和游客分类由 categories API 驱动。本次沿用已有实现，不增加前端图片映射或分类数组。
- 追加 demo 专用 V015 种子，按商品与分类业务编码匹配实际 ID；只替换 V014 已知摘要的占位主图，更新商品 revision，保留旧文件和解绑记录。原迁移与固定评测账本不改。
- 图片装入脚本读取清单，所有源文件和已存在目标通过摘要校验后才复制；演练不落盘，重复装入不覆盖，冲突明确失败。

验证：

- `COMMERCE_MEDIA_PG_CONTAINER=commerce-pg-real-test-postgres-1 python scripts/test_demo_media.py`：4 项通过。覆盖 JPEG 真实尺寸/字节数/摘要与 SQL 一致、演练与重复复制、无效清单和目标冲突、真实 PostgreSQL 增量替换与重复执行、运营图片及分类变更保护。PG 用例仅写会话临时表并回滚，使用非演示固定 ID 验证业务编码查找。
- `pnpm --dir frontend test -- --silent`：13 个套件，54 项通过。
- `pnpm --dir frontend build`：商城与后台均成功。
- 确认 JDK 21.0.13.1 后运行 `.\backend\mvnw.cmd -f backend/pom.xml test`：516 项，失败 0、错误 0、跳过 166；跳过项未作为真实环境通过证据。摘要见 reports/demo-product-photos-maven.log。
- `openspec validate complete-storefront-purchase-flow --strict` 通过；diff 空白检查通过。

按 java-code-review 完成 SQL 主智能体自查：关注升级范围、已运营数据保护、唯一约束、商品/资产锁、修订同步及异常事务回滚，未发现阻断项。失败场景为同键不同元数据或已绑定新资产时抛错，由 Flyway 事务回滚，禁止覆盖原图或修改旧迁移校验和。

未执行运行中应用升级与本次浏览器实机验收。当前运行的旧隔离应用没有开放新目录接口，未改其业务数据。新建 demo 环境自动装图并迁移；已有媒体卷须先补齐文件再升级，部署说明见 docs/product-media.md。恢复使用升级前的数据库和媒体配套备份。
