# 结算预览与幂等提交协议

版本 v1.0 · 2026-12-23（商城购买流程第 5 组）

新结算采用「限时预览 → 显式确认 → 幂等提交」两段式，旧 `POST /api/customer/orders` 直接下单契约保持不变并复用同一价格、库存与目录校验。服务器不信任客户端金额，运费恒为零。

## 1. 接口

| 方法 | 路径 | 请求 | 说明 |
| --- | --- | --- | --- |
| POST | `/api/customer/checkout/previews` | `{ addressId, acceptPriceChanges }` | 生成 10 分钟预览（201），不预占库存 |
| GET | `/api/customer/checkout/previews/{id}` | — | 读取本人未过期且未消费的预览 |
| POST | `/api/customer/checkout/orders` | `{ previewId, idempotencyKey }`，可用 `Idempotency-Key` 头覆盖 | 幂等提交订单（201） |

所有入口需要 CUSTOMER 会话与 CSRF；归属只取服务端身份。

## 2. 预览规则

- 冻结本人地址 ID、地址修订与收货快照，以及选中购物车条目 ID、SKU、数量、修订与确认单价；默认有效期 10 分钟。
- 返回 `totalAmount`、`shippingFee = 0`、有效期与逐项明细。¥129×2 + ¥60×1 = ¥318、运费 ¥0。
- 只纳入勾选且当前可售的条目；下架或库存不足的勾选项保留在购物车供删除，不进入本次预览与提交，并在提示中说明「库存不足」。
- 购物车确认价与当前价不一致时，若 `acceptPriceChanges = false`，返回 409 与 `priceChanges` 清单，不生成预览；顾客显式接受（`true`）后先更新条目确认价与修订，再按当前价生成预览。
- 预览生成后修改数量、勾选、地址，或预览过期，提交时均拒绝并要求重新预览。

## 3. 幂等与事务

- 提交请求按 `(owner_id, idempotency_key)` 唯一；摘要由预览 ID、地址快照与冻结条目规范化计算，同键异参返回 409，不同顾客完全隔离。
- 成功重放先查询已有幂等结果，再校验预览是否过期或消费，因此响应丢失后可用原请求取回原订单，不会二次下单或二次预占。
- 并发唯一键竞争后，在独立可用事务读取已提交结果，不在已中止的 PG 事务中继续查询。
- 固定锁序：`accounts → checkout_submissions → checkout_previews → cart_items → categories → products → skus`。购物车写入只锁 `accounts → cart_items`，地址维护只锁 `accounts → addresses`，目录锁只按 `categories → products → skus`，无反向依赖。
- 同一事务内完成：订单与地址/商品快照、库存预占与流水、精确移除本次选中购物车条目、消费预览、记录幂等结果。任一步失败整体回滚，不留部分订单、预占或购物车删除；支付失败不恢复已移除条目。
- 历史预览的 `cart_item_id` 仅作快照引用，不设实时外键，以便下单后精确移除选中条目。

## 4. 页面行为

- 结算表单按输入匹配本人地址条目；没有匹配时先创建一条本人地址，再生成预览。
- 首次提交遇到变价会停在预览确认区，列出上次确认价与当前价，不会静默按新价下单；顾客显式点击「确认当前价并重新预览」后才按新价提交。
- 首次提交遇到售罄会提示「库存不足」并刷新购物车；再次提交剔除失效条目，只结算可售商品，失效条目仍留在购物车供删除。
- 一次提交意图复用同一幂等键；重复点击或响应丢失后再次点击复用原键，不会生成第二笔订单。失败不清空购物车，支付失败也不恢复已移除条目。
- 订单地址来自下单快照，地址簿后续编辑不影响历史订单。

## 5. 验证

```bash
./backend/mvnw.cmd -f backend/pom.xml test
COMMERCE_PG_CHECKOUT_IT=true ./backend/mvnw.cmd -f backend/pom.xml test -Dtest=PostgresCheckoutTest
```
