# 第六组：发布激活与端到端验收实施计划

范围：OpenSpec `deliver-commerce-mvp` 的 6.1–6.3。执行原则：核心与复杂逻辑（激活校验、原子切换、版本固定）先写失败测试再实现；页面、脚本和演示数据直接实现后验证。不在本组提交、推送或合并。

## 目标

1. **6.1** 增加「发布生效」能力：候选索引就绪后，通过向量检索可见性、代表性问法和口径对账校验，再在 MySQL 事务内一次切换生效版本。构建中、构建失败或校验失败时旧版本继续服务，并显示失败原因；重试成功后新规则与知识同时生效。
2. **6.2** Playwright 证明支付后看板与问数使用同一条件取得 ¥318、1 笔、3 件并能打开授权明细；从看板追问「只看家居」得到 ¥258 和 2 件。
3. **6.3** 演示并验证发布「实付按订单创建时间归属」的 V2 后：同一区间的新查询与看板按 V2 重算，已保存的 V1 回答仍显示 ¥318、原日期、原图表数据和 V1。
4. 回填 `openspec/changes/deliver-commerce-mvp/tasks.md` 的 6.1–6.3，并把验证记录写入文档。

## 现状

- 已经具备：草稿冻结、异步索引构建（`KnowledgeBuildWorker` → `KnowledgeBuildService.processNext`）、候选检索（`/builds/{version}/search`）、候选试问（`/builds/{version}/trial`）、生效版索引准备（`/active-index`）、每轮问数在加载节点固定版本（`LoadContextService` 写 `run.releaseVersion`，后续节点只读该字段）。
- 缺口：没有任何代码写入 `analytics_active_release`；候选完成后无法生效。`knowledge_builds` 没有激活时间、激活人、激活失败原因。前端没有发布按钮。PUB-02/03/05/06/07、E2E-01/02 尚无自动化。

## 设计

### 数据与持久化（V009）

`knowledge_builds` 增加：

```sql
ALTER TABLE knowledge_builds
    ADD COLUMN activated_at TIMESTAMP(6) NULL,
    ADD COLUMN activated_by BIGINT NULL,
    ADD COLUMN activation_error VARCHAR(1000) NULL,
    ADD CONSTRAINT fk_build_activated_by FOREIGN KEY (activated_by) REFERENCES accounts(id);
```

`analytics_releases.activated_at` 已由 V007 提供，不重复建模。构建状态保持 `QUEUED/BUILDING/INDEXED/FAILED`，是否生效由 `analytics_releases.activated_at` 与 `analytics_active_release` 判断，避免改 CHECK 约束。

### 激活接口

`POST /api/admin/knowledge/builds/{version}/activate`（管理员）。

1. 读取构建；不存在 404；`status != INDEXED` 时 409 并带上构建失败原因（若 FAILED）。
2. 已是当前生效版：幂等返回，不重复执行校验。
3. 校验（在事务外执行，远程调用不占事务）：
   - **向量检索可见性**：取候选问法（最多 3 条 `QUESTION_EXAMPLE`，无则取首条 `BUSINESS_ALIAS`），用 `KnowledgeVectorIndex.search(build, title, null, 20)` 按候选版本检索，必须至少命中一条候选条目；异常或空结果记为校验失败。
   - **代表性问法**：对同一批问法逐条调用 `AgentConversationService.trial(version, question)`，状态不得为 `RETRYABLE_FAILURE`；配置了 `expectedIntent` 时必须与返回状态一致（`CLARIFY`/`EXPLAIN`/`QUERY`）。
   - **口径对账**：用候选规则与当前生效规则分别对「最近 7 天」执行 `AnalyticsService.queryAtVersion`，逐指标记录新旧值；任一版本执行异常即校验失败。对账结果随响应返回，供管理员确认影响。
4. 校验失败：写 `activation_error`（安全摘要，不写模型/向量原始响应），抛 409，生效指针不变。
5. 校验通过：`@Transactional switchTo(version, adminId)`：
   - `SELECT ... FOR UPDATE` 锁 `analytics_active_release`；
   - 复核构建仍为 INDEXED；
   - `UPDATE analytics_active_release SET release_version = ?`；
   - `UPDATE analytics_releases SET activated_at = CURRENT_TIMESTAMP(6) WHERE version = ?`；
   - `UPDATE knowledge_builds SET activated_at, activated_by, activation_error = NULL`。
6. 进行中的问数不需要额外处理：`LoadContextService` 在加载节点已固定 `run.releaseVersion`，后续召回、查询、保存都只读该字段。

### 接口与展示

- `KnowledgeBuildVO` 增加 `active`、`activatedAt`、`activationError`。
- `knowledge-client.ts` 增加 `activate(version)`。
- `KnowledgeScreen.vue`：INDEXED 且非生效版的构建显示「发布生效」按钮（二次确认），生效版显示「当前生效」，失败显示原因；激活后刷新列表。

### 验收用例

- PUB-02：真实 Milvus 构建 V2（新增测试别名和近义问法），激活成功；新版本精确别名与向量检索均命中新条目；发布记录含管理员、时间、状态、版本。
- PUB-03：向量写入失败（构建 FAILED）和候选检索校验失败（检索返回空）两种情况下激活被拒，`activation_error` 有原因，`analytics_active_release` 仍为 V1，看板与问数按 V1 计算，原别名可用。
- PUB-04/05：失败后重试同一版本成功；停用条目重新发布后精确与向量召回都不返回该条目。
- PUB-06：问数在召回节点阻塞时激活 V2，恢复后该轮召回、查询、保存均带 V1；随后新轮次为 V2。
- PUB-07 / E2E-02：V1 保存 12-09 的 ¥318；发布 V2（实付按 ORDER_CREATED_AT）后同一区间新查询为 ¥0（样本 12-08 下单、12-09 支付），12-08 查询为 ¥318；历史回答仍为 ¥318、原日期、原图表、V1。
- E2E-01 / 6.2：浏览器完成支付后 60 秒内，看板与问数同条件 ¥318/1 笔/3 件并打开授权明细；从看板追问「只看家居」得 ¥258/2 件。

## 任务清单

1. `backend/src/main/resources/db/migration/V009__release_activation.sql`：新增激活列。
2. `backend/src/main/java/com/commerce/dataagent/mapper/KnowledgeMapper.java`：`build` 查询补激活列；`activationFailed(version, error)`、`markActivated(version, adminId)`。
3. `backend/src/main/java/com/commerce/dataagent/mapper/AnalyticsMapper.java`：`lockActiveVersion()`、`switchActive(version)`、`markReleaseActivated(version)`。
4. `backend/src/main/java/com/commerce/dataagent/service/knowledge/ReleaseActivationService.java`：校验 + 切换 + 失败记录 + 幂等。
5. `backend/src/main/java/com/commerce/dataagent/controller/KnowledgeBuildController.java`：新增 `POST /builds/{version}/activate`。
6. `backend/src/main/java/com/commerce/dataagent/domain/vo/KnowledgeBuildVO.java` 与 `KnowledgeBuildPO`：增加激活字段。
7. `backend/src/main/java/com/commerce/dataagent/service/knowledge/KnowledgeBuildService.java`：视图补 `active`/激活字段。
8. `frontend/shared/knowledge-client.ts`、`frontend/admin/KnowledgeScreen.vue`：发布按钮与状态展示。
9. 测试：
   - `backend/src/test/java/com/commerce/dataagent/service/knowledge/ReleaseActivationServiceTest.java`（Mockito）：非 INDEXED 拒绝、检索为空拒绝且不改指针、代表性问法失败拒绝、已是生效版幂等、成功后调用切换。
   - `backend/src/test/java/com/commerce/dataagent/service/agent/AgentMySqlMilvusTest.java` 补充 PUB-02/03/05/06/07 场景（真实 MySQL/Milvus，模型替身）。
   - `frontend/tests/browser/agent.spec.cjs` 补 E2E-01（支付 → 看板 → 问数 → 明细 → 家居追问）。
   - `frontend/tests/browser/knowledge.spec.cjs` 补发布流程（构建 → 校验 → 生效 → 停用条目再发布）与 E2E-02（历史答案保留）。
10. 文档：`docs/agent-validation.md` 追加第六组验收记录；回填 `tasks.md` 6.1–6.3。

## 验证命令

```powershell
$env:JAVA_HOME='C:/Users/wodoux/.jdks/jdk-21.0.13.1+2'
$env:Path="$env:JAVA_HOME/bin;$env:Path"
.\backend\mvnw.cmd -f backend/pom.xml test
pnpm --dir frontend test
pnpm --dir frontend build
openspec validate deliver-commerce-mvp --strict
```

真实 MySQL/Milvus 用例按既有隔离项目 `commerce-dataagent-task5-test` 串行执行；Playwright 使用 `COMMERCE_BROWSER_CHANNEL=chrome` 与测试 URL。

## 执行结果（2026-12-11）

- 激活链路按设计落地：`ReleaseActivationService` 依次校验 INDEXED、候选向量逐条可见、代表性问法 trial、近 7 天口径对账，然后在单事务内切换指针；失败写 `activation_error` 并保留旧指针，重试复用候选版本。
- 候选对账使用 `AnalyticsService.previewRules`（管理员试算），因为 `queryAtVersion` 会拒绝未激活版本。
- 测试实际落在 `ReleaseActivationMySqlMilvusTest`（PUB-02/03/04/06，4 例，含在途激活）与 `frontend/tests/browser/release.spec.cjs`（E2E-01、E2E-02/6.3，2 例）；原 agent/knowledge 用例未改动。`agent.spec.cjs` 的 AGT-08 在重启 Milvus 后增加健康等待，避免后续用例检索失败。
- 结果：后端单元 70 项通过（9 项真实依赖默认跳过）；全新隔离库上真实 MySQL/Milvus 9/9 通过；Jest 4/4；Chrome Playwright 整套 13/13 通过；`tasks.md` 6.1–6.3 已勾选，验收记录见 `docs/agent-validation.md`。
