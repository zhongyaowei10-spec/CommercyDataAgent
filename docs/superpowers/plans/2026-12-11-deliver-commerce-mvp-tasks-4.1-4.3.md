# 第 4 组管理员配置与候选索引实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [x]`) syntax for tracking.

**Goal**：管理员维护四类经营知识与指标规则，预览变更，冻结候选版本并构建可重试、版本隔离的 Milvus 索引。

**Architecture**：草稿保存在 MySQL，使用修订号防止覆盖。规则试算复用第 3 组查询与校验，所有数据库访问经 MyBatis。提交构建在一个事务内冻结规则、知识、Embedding 标识和条目稳定 ID，后台任务写真实 Milvus，成功后标为 INDEXED。

**Tech Stack**：Java 21、Spring Boot 4.1.3、MyBatis 4.0.0、Spring AI Milvus Store 2.0.3、Milvus SDK 2.6.21、Vue 3.5、MySQL 8.4。

**Spec**：[知识与发布规格](../../../openspec/changes/deliver-commerce-mvp/specs/analytics-knowledge-release/spec.md) · [CFG 与 PUB 用例](../../mvp-test-plan.md#6-管理员指标配置) · [根目录规范](../../../AGENTS.md)

## 全局约束

- 遵守根目录 AGENTS.md。使用普通 DTO、VO、PO、显式类型、清晰循环和构造器注入。按 controller/service/mapper/domain/config/exception 分层。
- 只有管理员可访问编辑、试算和构建接口，服务入口也验证角色。运营和顾客的修改请求返回 403，保留 CSRF。
- 草稿包含指标释义、业务别名、问法库、数据库字段口径。指标和字段的物理映射来自获准目录。文本、未知数据集及不兼容维度不能进入可执行 SQL。
- 试算原规则与候选规则使用同一请求区间，返回版本、实际时间和结果。组合规则支持 ADD、SUBTRACT、RATIO，错误定位指标和字段。
- 第 4 组完成候选索引，生效指针仍由第 6.1 项切换。重试沿用候选版本和条目标识，草稿后续修改不影响候选。
- 向量使用 Spring AI Milvus Store 检索，SDK 执行同一稳定文档 ID 的 upsert，防止 insert 重试产生重复记录。检索同时过滤版本、知识类型、Embedding 标识。
- 本组集成用例使用真实 MySQL 和 Milvus，Embedding 替身由专用测试 profile 显式启用。默认运行使用配置的远程 Embedding，缺少配置时构建记录失败原因。真实语义模型及 Graph 试问在 5.4 与 5.1–5.3 验收。
- 当前聊天在 `codex/task4-knowledge-index` 执行，使用独立 Compose 项目 `commerce-dataagent-task4-test` 和端口 18088。

## Review Focus

- 多个窗口保存旧修订号返回冲突，提交构建重复请求返回同一候选。
- 候选冻结后继续改草稿或停用条目不会改变该候选，停用仅排除新版。
- 循环依赖、空值、未获准字段和求和文本返回可定位错误，线上版本保持不变。
- Milvus 中途写入失败或进程重启可恢复，数据库持久化状态真实，重试逻辑与稳定主键保持一致。
- 检索候选必须验证管理员权限；普通线上查询只使用生效版本。日志及错误反馈不包含模型凭据。

<!-- openspec-task: 4.1 -->
### Task 1: 四类知识与指标草稿编辑

**文件**：新增 `backend/src/main/resources/db/migration/V006__knowledge_drafts.sql`、`KnowledgeMapper.java`、`KnowledgeDraftService.java`、`KnowledgeController.java` 及 DTO/VO/PO，新增 `frontend/admin/KnowledgeScreen.vue`、`frontend/shared/knowledge-client.ts`，修改 `AdminScreen.vue`。测试为 `tests/knowledge-smoke.ps1` 与 `frontend/tests/browser/knowledge.spec.cjs`。

**接口**：`/api/admin/knowledge/drafts` 创建草稿，`/{id}` 查看，`/{id}/entries` 保存知识，`/{id}/rules` 保存指标规则，写请求带 revision。草稿初始复制生效规则及知识，保存后返回新修订。

- [x] 写 CFG-01 和权限测试，观察未实现接口返回 404，浏览器无知识维护入口。
- [x] 实现 MyBatis 持久化、知识类型、目标字段与指标校验、修订号控制和后台编辑页面。
- [x] 验证四类知识重读一致、规则统计时间、聚合与组合可编辑，运营修改与提交构建被拒绝。

<!-- openspec-task: 4.2 -->
### Task 2: 规则校验与共享试算

**文件**：`KnowledgeDraftService.java`、`AnalyticsRules.java`、`AnalyticsService.java`、规则 DTO、知识编辑页面与相关测试。

**接口**：`/{id}/validate` 校验整份规则，`/{id}/preview` 接收筛选，返回当前版本结果及草稿规则结果。共享查询增加管理员专用草稿试算入口，使用原范围及实际授权。

- [x] 先写 CFG-02–05，观察试算未实现。样本为跨日 ¥318 支付，时间字段改动归日从 12-09 到 12-08。
- [x] 复用共享查询执行已校验草稿，不创建生效发布。错误明确包含指标标识及出错字段，拒绝未知数据集、维度和关联。
- [x] 验证净额 ¥318−¥318=¥0、订单去重为 1、零分母无法计算、文本求和及循环依赖被拦截，线上仍为原规则。

<!-- openspec-task: 4.3 -->
### Task 3: 候选快照、Milvus 构建及重试

**文件**：追加候选表迁移，新增 `KnowledgeBuildService.java`、`KnowledgeBuildWorker.java`、`KnowledgeVectorIndex.java`、Embedding 配置及模型适配，补充候选状态页面、Compose 配置和测试。

**接口**：`/{id}/builds` 冻结提交，`/builds` 查看记录，`/builds/{version}/retry` 重试，`/builds/{version}/search` 候选检索。状态为 QUEUED、BUILDING、INDEXED、FAILED，包含管理员、修订、时间、失败原因及向量数。

- [x] 先写构建端点 RED 与工作器失败状态单元测试。
- [x] 实现冻结事务、幂等提交、后台租约与失败恢复、同主键 upsert 和版本过滤检索。Embedding 调用有超时，集合按模型与维度隔离。
- [x] 真实 Milvus 验证写入、检索可见、版本与知识类型过滤、同版本重试唯一性及停用条目退出新版。通过停启独立测试 Milvus 复现失败并恢复重试。
- [x] 跑 Java/Jest/Playwright 与共享指标、交易回归，独立审查重要问题，验收后更新计划与 tasks.md 并创建本地提交。

## 验收记录（2026-12-11）

- Java 21 Maven clean package：25 项测试通过；前端构建通过，Jest 2 项通过。
- 独立环境 `commerce-dataagent-task4-test`（18088）基础连接、身份权限、SHOP-01–08、MET-01–07 均通过。
- CFG-01 的四类知识编辑、修订冲突与角色隔离，CFG-02–05 的规则试算和错误拦截通过；CFG-01 的 Graph 试问留在第 5 组。
- 真实 Milvus 候选构建、冻结快照、版本及类型过滤、停用隔离通过。直接核对物理记录数，完成后重复构建仍无重复；停启测试 Milvus 后，失败候选原版本重试恢复成功。
- Playwright 全部 7 项通过，包含 2 项知识管理、2 项看板和 3 项交易场景。
- 独立只读审查发现的问题已通过失败用例复现并修复：候选明细越权、组合指标固定过滤被忽略、编辑目标被覆盖、新建规则继承过滤、Embedding 配置变化后查错集合。
- 将服务入口鉴权、显式 UUID 绕过知识条目上限、同名模型不同端点三项审查建议提升为必须修复项，均通过 RED→GREEN 验证。未遗留本组审查问题。

## 实施裁定与边界

- 在当前目录从第 3 组建立 `codex/task4-knowledge-index` 分支，使用独立测试 Compose，避免干扰其他演示环境；后续合并需选择正确基线。
- 集成测试使用显式测试 profile 的确定性 Embedding，连接真实 Milvus。缺少供应商凭据时无法证明中文语义质量，该项由 5.4 真实模型验收承担。
- 第 4 组止于 INDEXED 候选；生效切换、代表性问法和 Graph 对账属于第 5、6 组。候选不会进入普通经营查询。
- 组合指标暂不接受固定商品或品类过滤，校验明确拒绝，需在基础依赖上配置；复杂组合过滤语义需后续单独设计。
- 冻结的模型或维度与运行配置不一致时明确返回冲突；重试旧候选需恢复原模型配置，更换配置须新建候选。
- 当前 Windows 会话按 PowerShell 执行和记录任务验收，保存等价的命令与退出结果，不依赖仅提供 Bash 的 task-start/task-done 脚本。
