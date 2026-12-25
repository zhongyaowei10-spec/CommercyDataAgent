# PostgreSQL 业务 SQL 与事务约定

本文件对应迁移第 2 组。业务、库存、支付/退款、经营汇总和知识草稿 Mapper 已转为 PG，Graph 方言、向量发布和评测运行链路仍由后续组完成，不代表整个应用已迁移验收。

## 数据访问与接口契约

- 分类、商品和 SKU 使用 MyBatis 的 `INSERT ... RETURNING id`，声明 `affectData=true` 及写后缓存刷新，在业务事务内原子取得主键，不再调用 `LAST_INSERT_ID()`。不向请求 DTO 增加主键字段，也不依赖下一次连接的状态。
- 其余既有主键回填保留 MyBatis generated keys。知识草稿与会话的真实 PG 回归已验证新增 ID 可读。
- 返回 Map 的驼峰字段使用双引号 SQL 别名，例如 `productId`、`categoryId`、`unitPrice` 和流水 `occurredAt`。数据库默认折叠未引用别名，不应据此改变前端字段。
- JSON 文本通过参数绑定与显式 `CAST(... AS jsonb)` 写入，SQL NULL 与 JSON null 分开保留。不会将整个连接切换为未指定字符串类型，也不会拼接 JSON。读取继续使用原字符串契约，大额小数不能先转 double。
- 时间绑定继续使用 Instant，PG 列为 timestamptz，应用角色时区为 UTC。交易状态与事件类型沿用原枚举及字符串值，布尔字段按真实 boolean 映射。
- 账号查询对用户名使用 lower 比较，数据库保留原规范用户名作为认证身份。V005 为账号、分类/商品/SKU 编码和分类名称增加 lower 唯一索引，阻止仅大小写不同的重复对象。业务编码按原校验仅允许 ASCII 字母、数字、下划线和连字符。不会模拟所有 MySQL 重音和排序规则，非 ASCII 名称使用 PG 本地排序规则。
- 知识条目、指标规则及索引登记使用明确冲突目标的 `ON CONFLICT`。库存版本条件更新、草稿修订号及构建令牌的受影响行数判断保持原值，不利用 MySQL 的 0/1/2 upsert 返回差异。

## 交易原子性与并发

沿用 PG Read Committed，不新增全局隔离设置或自动业务重试。结算按原顺序锁分类、商品及 SKU，创建订单、记录状态、预占库存和保存成交快照属于同一事务。订单写入失败时，预占和流水也必须回滚。

支付及退款先锁定目标订单，持有订单锁时检查幂等键与成功事件。成功事件和库存变动在同一事务内提交。两个支付回调竞争同一订单时，后到者看到成功事件，不再调用资金网关、重复扣库存或写第二个成功事件。库存仍由版本条件更新与库存约束共同保护。

失败资金尝试作为可提交结果返回，再由外层转换为业务错误。相同键不隐式重试网关，新键才是显式重试。退款失败保持活动申请，成功前不恢复库存。SQL 约束失败使用 PostgreSQL SQLSTATE 判定，库存检查约束为 23514，不再断言 MySQL 厂商错误码 3819。

## 经营查询与指标试算

查询时间边界由 Java `AnalyticsTimeRanges` 按 Asia/Shanghai 计算为 UTC 半开区间。SQL 直接比较真实事件或下单时间，不能先格式化后筛选。日分组显式使用 `AT TIME ZONE 'Asia/Shanghai'` 与 date_trunc/to_char，不依赖连接或数据库会话当前时区。

实付、支付订单及销量使用已发布规则选择的支付事件时间，退款独立按退款事件时间。订单去重以当前筛选维度中的订单 ID 为准。金额按成交明细快照聚合，保留原 SKU 和分类归属；分组键使用 text，不能使用会截断标识符的固定长度 char。

固定核心账本的预期仍为实付 1095.00、退款 279.00、支付订单 9。北京时间 12 月 9 日实付 537.00，其中家居 417.00，并与相同筛选的成交明细求和一致。12 月 10 日实付 210.00，退款单独为 189.00。独立秒级区间可核对 318.00 支付的包含起点、排除终点。

管理员将实付统计时间由支付日改为下单日时，草稿预览可将跨日的 318.00 归入前一日，已生效查询仍读原规则。同期基期为零时百分比为 null 并提供原因。合法空区间汇总为 0，趋势和明细为空，不能混成一行零值明细。

## 验证与当前边界

设置 `COMMERCE_PG_BUSINESS_IT=true` 后，以下五个类使用真实 PostgreSQL，业务和资金网关的既有语义由相应断言验证。模型/尚未迁移的 Milvus Bean 在交易 Spring 上下文中显式替代，不作为向量检索验收。

```powershell
.\backend\mvnw.cmd -f backend/pom.xml -Dtest=PostgresBusinessMapperTest,CommerceLifecycleTest,CommerceConcurrencyTest,InventoryServiceTest,PostgresAnalyticsTest test
```

共 25 项。PostgresAnalyticsTest 复制结构和固定账本到专用测试数据库的 evaluation_facts，在其中使用独立事实身份查询，并将会话时区改为 America/Los_Angeles 以验证业务时区不变。正常 commerce 数据不被固定账本覆盖。测试退出清理本轮事实表，不改变线上权限。

完整初始化、引导角色和镜像说明见 [PG 部署说明](postgresql-deployment.md)。第 2 组使用专用容器 `commerce-pg-business-it`，端口 15439，数据库 `commerce_business_test`，标签 `commerce.task=migrate-to-postgresql-pgvector-group-2`。与第 1 组测试不能同时占用该端口。初始化和完整复现命令见本组验收报告。

评测 Mapper 的 JSON 写入、Agent AST/函数白名单与只读执行器、物理目录采集、实际 pgvector 向量构建尚未完成对应组适配，不能仅凭本组通过宣称 Agent 或评测平台完整可用。
