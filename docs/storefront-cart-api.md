# 购物车接口与持久化规则

版本 v1.0 · 2026-12-23（商城购买流程第 4 组）

购物车属于登录顾客本人，按 `(owner_id, sku_id)` 唯一，跨刷新与重新登录保留；不预占库存，也不是库存承诺。游客加入时由登录页引导登录，本阶段不合并游客购物车。

## 1. 接口

| 方法 | 路径 | 请求 | 说明 |
| --- | --- | --- | --- |
| GET | `/api/customer/cart` | — | 返回本人条目及当前可售/价格提示 |
| POST | `/api/customer/cart` | `{ skuId, quantity }` | 加入或按 SKU 合并，返回条目 |
| PUT | `/api/customer/cart/items/{id}` | `{ quantity, revision }` | 修改数量，显式确认当前价 |
| PUT | `/api/customer/cart/items/{id}/selected` | `{ selected, revision }` | 勾选或取消勾选 |
| DELETE | `/api/customer/cart/items/{id}?revision=` | — | 删除条目（204） |

所有写操作需要 CUSTOMER 会话与 CSRF；归属只取服务端身份，不信任请求中的 owner。

## 2. 规则

- 每人最多 100 种 SKU；单条数量 1–999；重复加入同一 SKU 合并并上限 999，不产生重复行。
- `confirmed_unit_price` 是顾客上次加入或调整数量时确认的单价；后台变价不会自动改写它。
- 当前只读查询会标注 `issue`：`UNAVAILABLE`（分类/商品/SKU 停用）、`OUT_OF_STOCK`（可售为零）、`PRICE_CHANGED`（当前价与确认价不同），正常为 `null`。
- 失效条目保留供删除；失效商品不能勾选或改数量，只能删除。
- 写入按顾客账号串行锁（`accounts ... FOR UPDATE`）并校验 `revision`，过期修订返回 409；并发加同一 SKU 会串行合并为一条。
- 结算成功后只移除本次选中的条目，未选中内容保留；支付失败不恢复已移除条目。

## 3. 页面行为与会话隔离

- 商城商品卡片的数量输入框与「加入购物车」直接读写持久购物车；刷新、退出重新登录后恢复本人条目与勾选。
- 购物车抽屉显示勾选、数量、上次确认价与当前价；下架、售罄、变价分别给出原因，失效条目保留供删除。
- 结算合计只统计已勾选且未下架/未售罄的条目，按上次确认单价计算；变价条目仍可进入预览以显式确认新价，未选中内容不参与订单，也不会在创建订单后被移除。
- 所有请求走当前登录会话作用域；退出或换人后旧响应不会写回页面，跨账号读取返回空购物车。

## 4. 验证

```bash
./backend/mvnw.cmd -f backend/pom.xml test
COMMERCE_PG_CART_IT=true ./backend/mvnw.cmd -f backend/pom.xml test -Dtest=PostgresCartTest
```
