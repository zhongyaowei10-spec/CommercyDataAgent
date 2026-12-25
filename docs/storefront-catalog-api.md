# 商品目录与后台查询接口

版本 v1.0 · 2026-12-22（商城购买流程第 3 组）

公开目录只读取真实后台资料：启用分类、在售商品、至少一个有效 SKU 和 `products.primary_asset_id` 指向的已绑定主图（`media_assets.product_id = products.id AND status='READY_BOUND'`）。旧 `/api/customer/catalog` 保持原 SKU 列表适配不变；新接口以商品为主，详情再返回规格。后台商品卡片按商品展示，起售价标明“起”，选择具体规格进入详情后按当前 SKU 真实价格与库存加购。

## 1. 公开接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/public/catalog/categories` | 启用分类，按 `sortOrder, id` 升序 |
| GET | `/api/public/catalog/products` | `keyword`、`categoryId`、`offset`、`limit` 筛选分页 |
| GET | `/api/public/catalog/products/{id}` | 商品详情、图片顺序与有效 SKU |

- `offset >= 0`，`limit` 为 1–50，默认 12；关键词最多 100 字符，按普通文本处理，`%` 与 `_` 不会变成 SQL 通配符。
- 商品列表按 `created_at DESC, id DESC` 稳定排序，返回 `total` 与当前页；空结果明确返回空数组。
- 列表项只有商品名、分类、主图地址、最低有效售价与可售数量；详情只有描述、图片地址、SKU 规格/售价/可售状态。
- 停售商品、停用分类、无有效 SKU 或无已关联主图的商品不进入公开目录。零库存 SKU 仍可展示，但标记售罄且不可加入购物车。
- 图片通过 `/api/media/{id}` 受控读取，接口不暴露 objectKey、宿主机路径或后台字段。
- 公开路径只允许 GET；写接口仍需要运营/管理员会话与 CSRF。

## 2. 后台分页查询

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/admin/business/products` | 商品名/编码关键词、分类、状态筛选分页 |
| GET | `/api/admin/business/skus` | SKU 名/编码关键词、分类、状态筛选分页 |
| GET | `/api/admin/business/stocks` | 同 SKU 查询，突出实存/预占/可售 |
| GET | `/api/admin/business/skus/{id}/movements/page` | `after`、`fromDate`、`toDate`、`offset`、`limit` 流水分页 |

- 后台 `offset >= 0`，`limit` 为 1–100；旧 `GET /api/admin/business` 与 `movements?after=` 保留兼容。
- 日期按 `yyyy-MM-dd` 输入，以 Asia/Shanghai 自然日转为左闭右开的 UTC 边界，数据库仍保存 UTC。
- 上架（重新保存为 ACTIVE）要求分类启用、至少一个有效 SKU、已关联主图；零库存允许展示售罄。新建商品可先落库再补齐资产，但公开目录不会提前展示。
- 分类 `sortOrder` 非负，越小越靠前；商品编码与 SKU 编码不区分大小写唯一，金额非负且最多两位小数。

## 3. 演示图片

`demo/media/HOME-01.png` 与 `demo/media/DIGITAL-01.png` 是受控演示图片。Dockerfile 在新建图片卷时装入它们；既有部署用 `scripts/seed-demo-media.ps1 -MediaDirectory <目录> [-Apply]` 复制并核对 SHA-256。V014/V020 按 objectKey 幂等登记资产与关联，不覆盖运营后续替换的图片或主图选择；V021 将历史关联回填到 `media_assets.product_id/position/bound_at` 与 `products.primary_asset_id`，V022 移除旧关联表与冗余 URL。

## 4. 页面行为

- 商城搜索框与分类导航调用公开接口；空结果给出明确提示，分页不重复不遗漏。
- 商品卡片按商品（而非 SKU）展示真实主图、分类、起售价（标「起」）与可售状态；列表只请求有界目录，不逐项请求详情，同一商品多个规格只占一张卡片。
- 「查看详情」显示描述、多图与规格；卡片上的「选择规格」按钮打开规格弹窗，明确购买数量并按选中 SKU 的真实售价与库存加入购物车。推荐、搜索和分页入口均从当前详情独立获取规格，不依赖当前列表包含该商品；售罄或失效商品明确阻止购买。未登录时由登录页的返回路径回到原商品。
- 页脚只说明全站免运费、未发货整单退款的真实边界，不再展示满额包邮、7 天无理由退换或领券入口。

## 5. 验证

```bash
./backend/mvnw.cmd -f backend/pom.xml test
COMMERCE_PG_CATALOG_IT=true ./backend/mvnw.cmd -f backend/pom.xml test -Dtest=PostgresStorefrontCatalogTest
pnpm --dir frontend test
pnpm --dir frontend exec playwright test --config playwright.catalog.config.cjs
```
