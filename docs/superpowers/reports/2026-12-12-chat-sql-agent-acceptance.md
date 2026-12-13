# ChatAgent / SqlAgent 协议验收记录

执行日期：2026-12-12（Asia/Shanghai）。唯一工作目录 `D:/git project/CommerceDataAgent`；分支 `codex/chat-sql-protocol`，基线 `6f6874be25fbd85a1489cba407f4580da558e892`。当前主智能体顺序实施并自查，未创建 worktree 或子智能体。代码与证据保留在本地，尚未提交、推送或合并。

## 实现与边界

ChatAgent 是唯一新轮入口。真实 StateGraph 的意图识别前置，聊天/解释/委派/校验/执行为显式条件边；所有 Agent 查数都委派 SqlAgent。看板继续使用共享指标服务，两者在相同绝对区间与规则下对账。

协议版本1；UI > 本轮明确文字 > 同一待澄清任务 > 默认。AUTO 不补 true/true，非法布尔组合/宽松转换在模型前400。SQL_ONLY 完成 AST/目录/参数/口径证明但不执行；RESULT_ONLY 的提问、历史和重试隐藏 SQL、绑定参数、模型口径正文。SQL 专业角色无执行器或会话 Mapper；外部模型只收到召回后的有界目录，完整授权快照由主流程独立校验。

V014 将聊天轮次规则版本改为可空，保留非空外键。确认、草稿、pending偏好和旧历史兼容；失败重试固定原截止时刻，规则更新要求重新提问。同期比较使用两个分别证明的候选，共用总预算、独立审计。若后一次失败，内部保留已完成执行供审计，用户响应隐藏部分结果。

## 验证结果

| 验证层 | 命令/证据 | 结果与范围 |
| --- | --- | --- |
| JDK | `java -version` | Microsoft OpenJDK 21.0.13.1 |
| 后端最终全量与打包 | `.\backend\mvnw.cmd -f backend/pom.xml package`；`backend-delivery.log` | 170项：115通过、55按环境开关跳过，0失败/错误；打包通过。此前做过clean，最后严格协议和历史/审计修复后重新全量验证。 |
| 既有相关隔离集成 | `AgentMySqlMilvusTest` 5、`SqlAgentGraphTest` 8、`ReleaseActivationMySqlMilvusTest` 5；`related-integration.log` | 共18项通过；真实MySQL/只读连接，Milvus或模型替身的组合按各测试注释区分。初轮同命令中的新fixture别名及架构检查失败，修复结果见下一行，不将整条初轮命令宣称为绿。 |
| 新协议隔离集成及架构 | `ChatSqlAgentIntegrationTest`、`ChatIntentRoutingTest`、`PackageBoundariesTest`；`gates-green.log` | 18/18：其中新协议真实MySQL/Milvus集成5项、路由3项、架构10项。模型/Embedding为显式测试profile。 |
| 升级与索引重开 | `ChatSqlMigrationUpgradeTest,SqlMilvusIndexTest`；`upgrade-reopen.log` | 2/2；V013存量轮次经V014升级保留，新增空版本聊天可写、错误非空版本仍被外键拒绝；真实Milvus索引可重开。 |
| 前端单元测试 | `pnpm --dir frontend test` | 34/34（5 suites） |
| 前端构建 | `pnpm --dir frontend build`，最终UI调整后 `pnpm --dir frontend exec vite build --mode admin` | shop/admin均通过；最终admin产物已重建并进入交付JAR。 |
| 浏览器（API mock） | `pnpm --dir frontend exec playwright test --config playwright.chat-agent.config.cjs`，相关修复后只重跑受影响用例 | 15项均通过：workspace10、business3、chat2。初轮重复目录元数据导致1项失败，修正UI后该项及最终三个Agent相关用例均绿。不能用mock浏览器证明后端零执行。 |
| 真实HTTP非法请求 | `http-invalid.json` | false/false、单侧字段、字符串布尔、数字布尔均400，轮次数不增加。 |
| 真实模型全流程 | `scripts/chat-sql-live-acceptance.ps1 -Resume -Recheck`；`live-final-recheck.log`、`live-acceptance.json` | 最终交付JAR上9/9，新会话复验，复用同一隔离订单；包含严格解码和有界模型目录的最终实现。 |

相关隔离集成共25项已分别通过（18 + 5 + 2）。默认全量的55个跳过包含需显式开启的集成/评测；本次未开启其余无关业务/大评测，不将其记为已运行。

## 真实依赖与问法

问答和SQL生成均使用 `.env` 中的 `deepseek-flash`，独立角色与协议；Embedding 为本地 Ollama `qwen3-embedding:0.6b`、1024维。MySQL 8.4，Milvus `v2.6.23`，独立项目 `commerce-chat-sql-protocol`，端口MySQL13329、Milvus19559、测试应用18129。本次不使用日常演示库。只读账号通过原 `scripts/provision-query.sql` 在该隔离实例准备。

样本通过顾客下单/模拟支付API建立：实付318、家居258，非日常经营数据。9项执行次数由真实SQL审计核对，并检查Graph路径。凭据未写入报告、提示词、轮次快照或日志；测试JVM通过Spring配置导入读取 `.env`。

| 场景 | 状态 | 规则版本 | 有效输出 | 实际执行次数 | 实际路径 |
| --- | --- | --- | --- | --- | --- |
| 问候 | CHAT | 空 | — | 0 | loadContext → recognizeIntent → resolveTask → composeAnswer → saveTurn |
| SQL概念 | CHAT | 空 | — | 0 | loadContext → recognizeIntent → resolveTask → composeAnswer → saveTurn |
| 口径解释 | EXPLAIN | V1 | — | 0 | loadContext → recognizeIntent → resolveTask → retrieveKnowledge → composeAnswer → saveTurn |
| 本周实付 | QUERY | V1 | BOTH | 1 | loadContext → recognizeIntent → resolveTask → delegateSqlAgent → validateSql → executeQuery → composeAnswer → saveTurn |
| 家居按天追问 | QUERY | V1 | BOTH | 1 | loadContext → recognizeIntent → resolveTask → delegateSqlAgent → validateSql → executeQuery → composeAnswer → saveTurn |
| 仅SQL | SQL_GENERATED | V1 | SQL_ONLY | 0 | loadContext → recognizeIntent → resolveTask → delegateSqlAgent → validateSql → composeAnswer → saveTurn |
| 仅结果覆盖文字SQL | QUERY | V1 | RESULT_ONLY | 1 | loadContext → recognizeIntent → resolveTask → delegateSqlAgent → validateSql → executeQuery → composeAnswer → saveTurn |
| 模糊销售额 | CLARIFY | V1 | BOTH | 0 | loadContext → recognizeIntent → resolveTask → composeAnswer → saveTurn |
| 转化率缺数据 | MISSING_DATA | V1 | BOTH | 0 | loadContext → recognizeIntent → resolveTask → delegateSqlAgent → validateSql → composeAnswer → saveTurn |

初轮真实模型曾误把口径解释判成聊天，SQL候选也曾重新计算周界、截断时刻、误填指标输出列、错排DAY参数。它们均被拒绝或未执行，没有放宽AST/口径证明；澄清提示词协议后验收通过。最终重验使用完整九项新会话，不以旧成功结果代替最终版本证据。运行时没有JSON正则修复或自动模型重试。

供应商原生 `strict JSON Schema` 请求通过本地HTTP stub检查；本次DeepSeek真实验收使用schema提示与完整Java严格校验路径。其他供应商的原生strict能力未做真实验收。

## 核心回归与主智能体自查

已观察RED→GREEN：输出优先级/非法组合、未知版本与非法格式/类型、有界模型目录、图条件边与零执行、仅结果历史投影、pending确认、固定asOf、执行前数据库身份、旧轮次执行状态、解析失败重试截止时刻、部分比较失败的内部审计/对外投影。修复后最终全量115项通过。

自查依据包括计划五项Review Focus、规范和完整未提交差异（含新文件）。检查了Graph真实条件边、SqlAgent无执行/会话写权限、原文业务regex生产决策移除、版本与物理目录复核、短事务、MyBatis、SQL证明、历史/重试投影和旧会话兼容。这是作者自查，非独立审查。

`review-package` 因提交范围为空未生成提交差异，改用本计划目录中的 `final-working-tree.patch`、`untracked-source-files.json` 和 `working-tree-review.md`；保持未提交交付。`baseline-preserved.json` 证明原AGENTS.md/compose.yaml修改完整保留，README原内容保留；index为空、无未解决冲突。DTO/VO协议聚合允许纯值引用，服务循环与数据对象I/O边界仍有架构门禁。

## 执行裁决

- Ruling: 在原 D: 目录建立功能分支，不建额外工作树 — 用户唯一目录约定优先 — 无隔离副本，保存 baseline.patch 防止混入已有修改。
- Ruling: 保留未提交交付及执行记录 — 避免把既有未提交改动混入任务提交，且本计划无提交步骤 — 记录依赖本地备份，不能只靠 git log 恢复。
- Ruling: 隔离依赖使用新项目 commerce-chat-sql-protocol、MySQL13329/Milvus19559 — 计划13319已被既有容器占用，禁止触碰既有数据 — 验收命令需显式传入端口。
- Ruling: 同期比较使用两个分别证明的只读候选，共享同一轮剩余预算 — 沿用严格单条 AST/指标证明，不放宽为未证明的复合SQL — 比较会增加一次只读调用和延迟。

## 待优化与未验证项

- Final: minor (deferred): 部分待补/缺数据提示仍显示字段或数据域代码（如time、VISIT_HISTORY），可后续补充中文标签；不影响分支、数据或执行权限。
- 未执行其他供应商的真实strict模式及无关大评测。
- 本地Ollama端点供宿主JVM使用；容器部署需按已有部署约定配置宿主可达地址。

## 本地证据与复验

本计划工作目录：`.superpowers/sdd/2026-12-12-chat-agent-sql-agent-protocol/`。保留完整日志、最终模型响应与SQL审计核对结果。最终验收订单 `1b730279-fcee-4994-a9dc-d89359c6c15c`、会话 `39` 均位于隔离实例。

隔离集成环境变量：`COMMERCE_BUSINESS_IT=true`、`COMMERCE_AGENT_IT=true`、`COMMERCE_BUSINESS_MYSQL_PORT=13329`、`COMMERCE_TEST_MYSQL_PORT=13329`、`COMMERCE_TEST_MYSQL_PASSWORD=commerce-test`、`COMMERCE_TEST_MILVUS_PORT=19559`。按上表选取对应 `-Dtest=...`，不要把默认13319误指向其他现有测试实例。

本次测试JVM与隔离MySQL/Milvus会在收尾停止，保留卷和证据；本地Ollama继续可用。报告不包含真实模型API key。
