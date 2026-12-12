# 交易、库存及 SQL 问数 Implementation Plan

> **For agentic workers:** 使用 executing-plans，由当前主智能体顺序执行、测试及自查；用户已授权开始实施，不再要求重复批准执行方式。

**Goal:** 补齐交易和库存事实，提供受控 SQL 问数及可复现评测资产。

**Architecture:** 向前 Flyway 迁移扩展当前业务，所有余额、成功事件及历史由业务事务同步维护。SQL 通道使用独立只读账号和投影视图，AST 校验后执行；现有固定看板继续服务，SQL 通道通过显式配置启用。

**Tech Stack:** JDK 21、Spring Boot/MyBatis/MySQL 8.4、Vue 3、现有模型/Milvus；新增固定版本 com.github.jsqlparser:jsqlparser:5.3（[上游发布说明](https://github.com/JSQLParser/JSqlParser/releases/tag/jsqlparser-5.3)），不修改已有依赖版本。

**Spec:** [设计文档](../specs/2026-12-12-commerce-business-and-text-to-sql-design.md)。用户新增约束：新表和新字段必须有简短中文 COMMENT。

## Global Constraints

- 单商家、单仓、人民币、无优惠、免运费、模拟支付退款；未发货整单退款及整单发货。
- 下单预占、支付扣库存、关闭释放、成功退款回补；历史未知不推测。
- 新增/扩展表列均添加简短中文 COMMENT，不重写旧迁移。
- 不触碰原工作目录已有 compose.yaml 修改，不迁移现有运行库；只在隔离测试库运行迁移。
- Java 显式类型、Lombok 数据对象、参数化 SQL、构造器注入；远程模型在数据库事务外。
- 主智能体连续执行；每任务记录验证，Review 为自查。真实模型验收需配置，未配置不得宣称通过。

## Review Focus

- 迁移遇到未知历史/不平预占必须显式识别，不能制造历史。
- 支付/退款失败需提交记录；重放、并发和超时边界不能重复变更库存。
- 查询子树的列、函数、CTE和关联都校验；不支持节点默认拒绝。
- 只读连接不可回落到应用写账号，超时必须取消，数据不能无限输出。
- 同轮目录/规则固定，保留集及标准答案不可进入检索知识。

## Task 1: 业务表迁移与查询基础

**Files:** `backend/src/main/resources/db/migration/V010__commerce_business.sql`；`backend/src/test/java/com/commerce/dataagent/service/business/BusinessMigrationTest.java`。

**Interfaces:** 产生设计5.2–5.5的表列和约束；旧 Mapper 仍可运行。集成测试通过 `COMMERCE_BUSINESS_IT=true` 显式连接独立MySQL端口13319。

- [x] 编写真实MySQL迁移测试，验证中文comment、原数据回填、未知时间、期初余额、约束及升级。
- [x] 执行测试观察迁移能力缺失的失败。
- [x] 实现向前迁移、旧成功事实回填、库存期初校验及业务约束。
- [x] 真实MySQL测试及默认Maven测试通过，记录并提交。

## Task 2: 库存流水和商品经营

**Files:** `mapper/BusinessMapper.java`、`service/business/InventoryService.java`、`service/business/CatalogService.java`、`domain/dto/business/*`、`domain/po/business/*`、`controller/BusinessController.java`、相关测试。

**Interfaces:** `InventoryService.change(long skuId, String type, int stockDelta, int reservedDelta, Long orderId, String key, String reason, String actor)`；`CatalogService` 提供有界列表及分类/商品/SKU维护、库存调整和流水查询。

- [x] 用真实余额测试预占、负调整、溢出、重复键、最后一件竞争及目录改分类历史隔离。
- [x] 先运行失败测试。
- [x] 同事务维护序号和库存流水，固定目录锁顺序；增加受运营/管理员角色保护的接口。
- [x] 测试通过并提交。

## Task 3: 订单历史、到期关闭与成交快照

**Files:** 现有 `CheckoutService`、`OrderLifecycleService`、`CustomerOrderMapper`；新增 `service/order/OrderHistoryService.java`、`OrderExpiryService.java`、`job/OrderExpiryJob.java`；订单集成测试。

**Interfaces:** 所有下单/支付/关单调用Task2库存服务；订单创建30分钟到期，状态更新和历史一起提交。

- [x] 写下单、重复关闭、到期边界、支付竞争及多SKU回滚测试；先运行失败。
- [x] 补商品可售校验、成交产品快照和CREATED历史，统一状态写入及有界超时扫描。
- [x] 新旧订单测试及架构测试通过并提交。

## Task 4: 支付退款尝试及履约时间

**Files:** `service/order/PaymentAttemptService.java`、`FulfillmentService`、`OrderLifecycleService`、相关Mapper/DTO/Controller、`RefundStatus`、客户端状态映射及测试。

**Interfaces:** 支付/退款接收可选 `Idempotency-Key`，旧调用仍成功；模拟失败仅由服务端配置控制；失败结果提交后返回，不自动重试。

- [x] 写失败后成功、同键不同载荷、重复重放、活动失败退款阻止发货、收货时间一致性测试；先观察失败。
- [x] 实现尝试记录、申请失败状态、显式重试、结构化原因及终态时间，不改变现有成功事件定义。
- [x] 所有交易/库存测试通过并提交。

## Task 5: 元数据目录、投影视图和只读部署

**Files:** `V011__sql_catalog.sql`、`mapper/SqlCatalogMapper.java`、`service/sql/SqlCatalogService.java`、`domain/dto/sql/*`、`scripts/provision-query.sql`、SQL目录测试。

**Interfaces:** `SqlCatalogService.snapshot(String releaseVersion)` 返回不可变目录/绑定/覆盖契约；生产查询schema通过部署脚本显式创建并授权，应用不自动创建账户。

- [x] 测试视图排除地址密码、目录包含所有开放列及关系、覆盖未知、目录漂移失败。
- [x] 执行失败测试；实现注释完整的目录表、版本绑定、视图以及只读部署模板。
- [x] 目录、漂移和数据库账号权限集成测试通过并提交。

## Task 6: SQL AST 校验与执行预算

**Files:** `domain/rule/sql/SqlPolicy.java`、`integration/query/ReadOnlyQueryClient.java`、SQL配置及单元/真实MySQL测试。

**Interfaces:** `SqlPolicy.validate(String sql, SqlCatalogSnapshot catalog, List<Object> parameters)` 输出规范SQL；只读执行使用单独凭据，5秒、1000行、1MiB、并发4，不配置则关闭。

- [x] 编写合法关联/子查询/CTE/UNION/窗口、嵌套越权、未知列、变量/函数/写入/锁/注释、笛卡尔连接测试，先观察失败。
- [x] 固定5.3解析依赖，所有未知AST结构拒绝，递归解析作用域、表列、参数及函数；实现执行取消和有界结果。
- [x] 权限拒绝、超时取消、输出限制及默认测试通过并提交。

## Task 7: SQL 生成、版本、会话及审计

**Files:** `integration/chat/SqlIntentModel.java`、`RemoteSqlIntentModel.java`、`service/sql/SqlAgentService.java`、`SqlAuditService.java`、`controller/SqlAgentController.java`、`V012__sql_audit.sql`、相关测试。

**Interfaces:** SQL端点接收现有会话ID和问题；先验证归属，固定版本/as_of，远程生成后校验执行；历史保留结果及列类型、SQL和版本。配置关闭时现有Agent不变。

- [x] 测试权限优先、条件追问/澄清、缺数据、发布中固定版本、历史不执行、失败重试及SQL指标契约；先运行失败。
- [x] 实现与现有会话集成的SQL问数流程、目录召回、受控生成及审计；模型协议要求参数化、显式计算定义。
- [x] 确定性模型替身与真实MySQL集成测试通过并提交。

## Task 8: 固定账本、规模生成与100案例资产

**Files:** `scripts/evaluation/*`、`evaluation/cases.json`、`evaluation/manifest.json`、生成器/评测脚本测试。

**Interfaces:** 固定seed=20261212；冻结北京时间2026-12-12 12:00；核心账本实付1095/9单/15件、退款279；100案例按60/20/20结构族划分。

- [x] 编写账本金额/客户/库存、不变量、规模重复生成、案例编号和分组无泄漏测试；先运行失败。
- [x] 实现隔离schema装载、边界模块、规模集、标准答案和评测报告；真实模型执行显式启用。
- [x] 核心与规模集对账、100案例资产检查及确定性评测通过并提交；没有模型配置只报告未验证。

## Task 9: 最小业务操作和SQL问数界面

**Files:** `frontend/admin/BusinessScreen.vue`、`frontend/shared/business-client.ts`、现有AdminShell/AdminScreen及AgentScreen、API类型/状态、前端测试。

**Interfaces:** 复用现有视觉及会话隔离；商品、SKU、库存调整和流水有最小入口；SQL结果表格显示列、范围、口径、截断和版本，功能未启用时保持现有问数。

- [x] 写角色、操作输入、失败提示和SQL结果/历史展示浏览器用例，先观察失败。
- [x] 实现有界操作表单、业务导航、SQL入口及有类型结果表，不重做UI。
- [x] 前端单测、构建和相关浏览器用例通过并提交。

## Task 10: 端到端验证与文档

**Files:** `docs/business-sql-validation.md`、README、执行记录及必要回归修复。

**Interfaces:** 汇总上述任务成果和实际验证，不把替身评测称为真实模型验收。

- [x] 串行运行JDK21全量测试、隔离MySQL迁移/并发/SQL测试、前端测试和构建、关键浏览器测试。
- [x] 自查设计覆盖、注释、数据一致性、权限和兼容性；发现缺陷先回归测试再修复。
- [x] 记录未配置的真实模型/Milvus或性能验收限制，保持SQL默认入口关闭直到门槛满足。
- [x] 提交变更并交付工作树、验证证据与剩余限制；不自动合并或推送。

## 实施收尾

用户后续要求全部提交回到主目录：10个实施提交已快进整合至 `D:/git project/CommerceDataAgent` 的 `main`，此目录为唯一 Git 工作目录。额外 worktree 的未提交文件先备份再移除；后续不创建 worktree。

2026-12-12：本地实施及隔离验证完成，133项后端测试全部通过；前端33项单测、双端构建和13项浏览器回归通过。100案例的参考结果中，78案例、87查询轮次完成参考检查，22行为案例未执行。真实模型三次验收及高级指标证明扩展未完成，SQL默认关闭。详细能力边界、实施判断与代价见 docs/business-sql-validation.md；没有将参考检查标为真实模型评测通过。
