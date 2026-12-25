# 商品图片：上传协议、权限与清理

版本 v1.1 · 2026-12-25（图片模型简化 V021 / V022）

商品图片以稳定资产 ID 归属商品：`media_assets` 直接保存 `product_id`、`position`、`bound_at`，`products.primary_asset_id` 是主图唯一来源（通过可延迟复合外键约束归属本商品），旧 `product_media` 与 `products.image_url` 已在 V022 收缩移除。文件保存在应用运行目录之外；当前唯一实现为本地目录 `LocalImageStorage`，未来更换对象存储只需替换 `ImageStorage` 实现，不改变图片身份或商品关联。

## 1. 边界与上限

| 项目 | 约束 |
| --- | --- |
| 格式 | 实际内容必须为静态 JPEG、PNG 或 WebP；声明 Content-Type 必须与实际格式一致 |
| 文件大小 | 单图不超过 5 MiB（5,242,880 字节），请求体限流式读取 |
| 尺寸 | 宽、高各不超过 8192 像素，总像素不超过 2000 万 |
| 拒收 | SVG、GIF、动画 WebP、多帧、损坏内容、伪 MIME、路径穿越文件名 |
| 关联 | 每个商品最多 10 张，位置 0–9 且唯一，必须且只能有一张主图 |
| 存储 | 默认 `/var/lib/commerce/media`，Compose 挂载独立 `media-data` 卷 |
| 解码 | JDK 21 ImageIO 不自带 WebP，固定 `com.github.gotson:webp-imageio:0.2.2` |

上传先按魔数和头部尺寸拒绝明显超限内容，再实际解码确认只有一帧且尺寸与头部一致。服务端生成 UUID objectKey，不使用客户端文件名；根目录规范化并拒绝 `..`、绝对路径、符号链接逃逸和覆盖已有文件。

## 2. 上传与商品保存协议

```
1. 运营/管理员  POST /api/admin/business/media   (multipart: file, CSRF)
   -> 201/200 { id, url, format, width, height, byteSize, status: READY_UNBOUND }
2. 运营/管理员  PUT  /api/admin/business/products/{id}/media
   body: { revision, items: [{ assetId, position, primary }] }
   -> { productId, revision: revision+1, items: [...] }
3. 任意访客    GET  /api/media/{id}
   -> 图片字节；Content-Type 按实际格式，X-Content-Type-Options: nosniff，Cache-Control: no-store
```

- 上传先落 `UPLOADING` 记录，再写临时文件并同文件系统原子提升，最后短事务置 `READY_UNBOUND`。文件 I/O 不在长事务内。
- 写文件或提升失败时删除临时与正式文件，记录 `UPLOAD_FAILED` 与原因；不返回成功，不产生可关联资产。
- 保存商品时先锁商品 `revision`，再按资产 ID 升序锁定新旧图集并集，校验格式状态、上传者权限与是否已被其他商品占用；先清空主图与整体解绑，再按请求顺序重绑，最后写入 `products.primary_asset_id` 并把 revision 加一。整体解绑后重绑避免交换两个图片位置时触发唯一约束。
- 同一商品继续使用的图片保留原 `bound_at`，新绑定使用本次时间，移除图片清空 `bound_at`。后台 API 的 `primary` 从 `products.primary_asset_id` 计算，不另设主图标记；空图集必须清空主图，且非空图集必须指定且只指定一张主图。
- 替换创建新资产、不覆盖旧文件；旧资产解绑后置 `READY_UNBOUND`，不会自动删除。保存失败时数据库回滚，旧归属、主图与旧文件保持原样。
- 后台可读取待关联与下架商品图片；游客只能读取已发布且分类启用的商品所引用的图片。`DELETING`/`DELETED` 图片对所有人不可读。

## 3. 权限

| 接口 | CUSTOMER | OPERATOR | ADMIN | 匿名 |
| --- | --- | --- | --- | --- |
| `POST /api/admin/business/media` | 拒绝 | 允许 | 允许 | 拒绝 |
| `GET/PUT /api/admin/business/products/{id}/media` | 拒绝 | 允许 | 允许 | 拒绝 |
| `DELETE /api/admin/media/{id}` | 拒绝 | 拒绝 | 允许 | 拒绝 |
| `GET /api/media/{id}` | 仅已发布引用 | 全部未删除图片 | 全部未删除图片 | 仅已发布引用 |

默认仅上传者本人可把 `READY_UNBOUND` 图片关联到商品，管理员可关联任意可用图片。所有写操作仍受 CSRF 保护。

## 4. 清理与残留

`DELETE /api/admin/media/{id}` 只允许管理员，且只允许清理无引用图片：

1. 锁资产，复核 `product_id IS NULL` 且无商品 `primary_asset_id` 引用，置 `DELETING` 并提交；
2. 事务外删除文件；
3. 成功后置 `DELETED`；删除文件失败则恢复原状态并返回冲突，不伪报成功。

并发关联与清理锁定同一资产：已建立的引用不会被删除，失败方得到明确冲突。上传中断或数据库失败留下的 `UPLOADING`/`UPLOAD_FAILED` 记录与临时文件不会被自动清理，须按 objectKey 清单人工核对；禁止批量删除未知文件。

## 5. 备份与恢复

备份必须成对保存：数据库元数据（`media_assets.object_key`、`sha256`、`product_id`、`position`、`bound_at`、`products.primary_asset_id`、迁移版本）与 `media-data` 卷中的实际文件。`scripts/storefront-media-backup.py` 记录迁移版本并按当前结构统计引用计数；恢复时按摘要核对文件存在与内容一致，缺文件要明确报告，不能把数据库恢复成功当作图片恢复成功。旧备份可在隔离目标恢复后再按 V021 / V022 升级，不直接覆盖运行中的新结构目标；开放写入后的回退用 `scripts/product-image-reverse.py` 在隔离副本反向转换，保留新增交易。维护窗口顺序见 [部署文档](postgresql-deployment.md)。图片不进入 pgvector，也不作为 RAG 知识来源。

## 6. 验证

### 演示实拍图与品类

商城的“家居”和“数码”来自 `categories` 数据，分别通过商品的 `category_id` 关联收纳篮与充电线；分类排序、筛选及停用状态由后台管理。游客、登录列表和详情均使用接口返回的图片 URL 渲染 `<img>`，页面不按分类名称、商品 ID 或 SKU 编码匹配图片。

实拍示例来源与摘要见 `demo/media/manifest.json`：收纳篮由 Ron Lach 拍摄，USB-C 线由 ready made 拍摄，均来自 Pexels。样图仅用于演示，不作为规格承诺。图片随项目保存，运行时不依赖外网图床。

新演示库由 demo profile 的 `V020__demo_product_photos.sql` 自动登记并关联实拍图（避免与结构迁移 V015 重号）。升级既有演示库时，**先装入文件，再运行 Flyway 迁移并启动应用**：

```powershell
# 先演练；目录须是应用实际使用的媒体目录。
.\scripts\seed-demo-media.ps1 -MediaDirectory D:\commerce-data\media
.\scripts\seed-demo-media.ps1 -MediaDirectory D:\commerce-data\media -Apply
```

Docker 新建媒体卷会从镜像装入文件；已有卷不会随镜像自动补文件，需在升级前把清单内文件装入原卷（可用 `docker cp` 逐项复制），再核对 SHA256。不要删除重建媒体卷。脚本读取清单，先全量核验，再复制；重复执行无变化，目标已有不同内容时拒绝覆盖。

V020 是历史旧结构种子（仅在 demo profile 执行），以商品与分类业务编码查询实际 ID，只替换 V014 已知摘要的原占位主图；空库按 V001–V020 → V021 扩展 → V022 收缩顺序得到最终结构，V021 自动把 V020 登记的主图回填到 `products.primary_asset_id` 与 `media_assets.product_id/position/bound_at`。运营替换过的图片和调整过分类的商品保持原样；旧图片解绑保留，新主图同步更新商品 revision。升级失败由 Flyway 事务回滚；恢复时使用升级前配套数据库与媒体备份，不改 V001–V020 的旧迁移校验和。正式环境通过现有后台上传和关联接口维护商品图片。

```powershell
# PG 用例仅使用临时表并回滚，不改容器业务数据。
$env:COMMERCE_MEDIA_PG_CONTAINER = 'commerce-pg-real-test-postgres-1'
python .\scripts\test_demo_media.py
```

```bash
# 规则、存储、上传、关联、读取、清理与架构边界
./backend/mvnw.cmd -f backend/pom.xml test

# 真实 PG 与真实文件目录（先启动 15439 隔离库并按 V001–V020、V021、V022 顺序迁移）
COMMERCE_PG_MEDIA_IT=true ./backend/mvnw.cmd -f backend/pom.xml test -Dtest=PostgresProductMediaTest,ProductImageMigrationPreflightServiceTest,ProductImageMigrationExpandTest,ProductImageMigrationReverseTest

# 浏览器真实上传与错误反馈（先启动配置 COMMERCE_MEDIA_DIRECTORY 的应用）
pnpm --dir frontend exec playwright test --config playwright.media.config.cjs
```
