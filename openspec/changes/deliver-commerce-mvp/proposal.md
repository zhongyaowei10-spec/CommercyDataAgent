# Proposal

## Why

首版需要用一套可复现的交易数据，验证顾客交易、后台看板和自然语言问数能形成可对账的闭环。规则发布后，新查询应按生效版本计算，运营仍能回看之前的答案和口径。

## What Changes

- 提供可登录的演示顾客、运营和管理员，以及两个品类、至少两个可购买 SKU。顾客可浏览、选购、填写地址、模拟支付和查看订单。
- 交付关单释放库存、录入运单并确认收货，以及未发货整单退款。用独立订单覆盖发货和退款路径。
- 固定看板与问数共享四项指标查询，支持日期、商品、品类筛选，提供日趋势、基本排行、一个同期对比用例和授权明细。
- 经营问数使用已确认的七个 Graph 节点，支持中文查数、口径解释、澄清、追问、缺数据和重试，并保留历史回答快照。
- 管理员可维护四类经营知识以及调整字段和计算规则，能够试算、发布至 Milvus、查看发布状态、重试以及停用后再发布。

### MVP Scope

以[需求文档 v0.3 的 MVP 范围](../../../docs/product-requirements.md#7-mvp-最小实现)与[验收标准](../../../docs/product-requirements.md#8-mvp-验收标准)为准。独立地址簿、完整商品运营和售后全量流程在首版后续完善。SOP 上传、文档问答、真实支付与物流、签收后退换、部分退款、多仓和多商家属于后续范围。

## Capabilities

### New Capabilities

- `storefront-checkout` — 演示顾客选购、地址、订单快照与库存预占。
- `order-fulfillment` — 模拟支付、关单、发货收货及未发货整单退款。
- `commerce-analytics` — 统一经营口径、看板、对比和授权明细。
- `analytics-agent` — 中文自然语言问数、Graph 分支、会话和历史结果。
- `analytics-knowledge-release` — 管理员指标编辑、四类知识维护、预览和 Milvus 版本发布。

### Modified Capabilities

## Impact

新增一个同源部署的 Spring Boot 应用及顾客端和后台入口。MySQL 持久化交易、规则、发布和历史回答，Milvus 提供经营知识向量召回。具体依赖和运行形态见[实现技术栈 v1.2](../../../docs/implementation-stack.md)。
