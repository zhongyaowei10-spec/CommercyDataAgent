# 订单查询分页与交易操作

版本 v1.0 · 2026-12-23（商城购买流程第 6 组）

旧列表接口 `/api/customer/orders` 与 `/api/admin/fulfillment/orders` 保持原响应不变；新分页接口提供有界查询与组合筛选。状态机、模拟资金失败/重试和退款幂等沿用原有实现，不重建资金通道。

## 1. 分页接口

| 方法 | 路径 | 参数 |
| --- | --- | --- |
| GET | `/api/customer/orders/page` | `status`、`fromDate`、`toDate`、`offset`、`limit` |
| GET | `/api/admin/fulfillment/orders/page` | `orderNumber`、`username`、`status`、`fromDate`、`toDate`、`offset`、`limit` |

- 返回 `{ items, total, offset, limit }`，按 `created_at DESC, id DESC` 稳定倒序；总数与筛选条件交集一致。
- 顾客接口强制 `username = 当前登录身份`，不能请求他人订单；后台接口需要 OPERATOR 或 ADMIN。
- `status` 必须是合法 `OrderStatus`；`offset >= 0`，`limit` 为 1–100；`fromDate/toDate` 为 `yyyy-MM-dd`，以 Asia/Shanghai 自然日转为 UTC 左闭右开区间，跨日边界明确。
- 后台详情新增 `paymentAttempts`（按尝试序号排序），仅后台角色可见；顾客详情该字段为空列表。

## 2. 页面行为

- 商城「我的订单」支持按状态筛选与翻页；详情展示商品与地址快照、物流、退款进度，状态变更后列表与详情同步。
- 后台「订单查询」支持订单号、顾客账号、状态、下单日期组合筛选和翻页；订单详情展示状态、支付尝试与退款记录。
- 继续支付、关闭订单、确认收货和未发货整单退款沿用原状态限制；过期页面操作返回冲突并刷新当前状态，不创建重复资金或库存事件。
- 模拟支付失败保留 `payment_attempts` 记录且允许显式重试；重复事件不重复记账。

## 3. 验证

```bash
./backend/mvnw.cmd -f backend/pom.xml test
COMMERCE_PG_ORDER_QUERY_IT=true ./backend/mvnw.cmd -f backend/pom.xml test -Dtest=PostgresOrderQueryTest
```
