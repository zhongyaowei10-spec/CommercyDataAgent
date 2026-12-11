# 第 5 组问数运行与验收记录

日期：2026-12-11。范围：OpenSpec `deliver-commerce-mvp` 的 5.1–5.4。原有确定性验收使用显式测试替身；后续真实模型验收结果见文末。

## 运行边界

- 七节点由真实 `StateGraph` 编译执行；仅 QUERY 进入经营查询，其余分支进入组装与保存。每轮以 JSON 值替换状态，历史直接读取保存快照。
- 模型坐标锁定：`com.alibaba.cloud.ai:spring-ai-alibaba-graph-core:2.0.3.0`、`org.springframework.ai:spring-ai-openai:2.0.3`。实际 JAR 已验证 `StateGraph(name, KeyStrategyFactory)`、`node_async`、`edge_async`、`addConditionalEdges`、`compile()`、`CompiledGraph.invoke(Map)`；状态键 `run` 使用 `ReplaceStrategy`。
- ChatClient 使用 2.0.3 的 `OpenAiChatModel.builder().options(OpenAiChatOptions)`，经 `call().entity(AgentIntentCandidate.class)` 得到候选。未使用旧版 `OpenAiApi` 签名。超时、格式错误、限流等统一形成安全的可重试状态，原始响应不写入答案。
- 模型只提供意图和覆盖项，Java 校验指标、日期、分组、商品/品类目录。没有自由 SQL。事务只用于抢占与保存；模型、Embedding、Milvus 和共享查询不放在会话写事务内。
- 会话按 owner 隔离，查询前校验运营/管理员；候选试问独立校验管理员与 INDEXED。普通问数每轮只取生效版，重试保留原问题与绝对区间。候选试问不更新普通会话确认条件。
- 北京时间解释问题，数据库和 JDBC 会话显式使用 UTC；区间是半开范围。自定义 datasource URL 同样应包含 `connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true`。

## 配置真实模型

在本地环境或部署密钥配置中注入，不能提交到仓库：

| 变量 | 用途 |
| --- | --- |
| COMMERCE_CHAT_ENDPOINT | OpenAI 兼容基础地址，通常以 /v1 结尾 |
| COMMERCE_CHAT_API_KEY | 问答密钥 |
| COMMERCE_CHAT_MODEL | 问答模型 ID |
| COMMERCE_CHAT_TIMEOUT_SECONDS | 1–60 秒，默认 30 |
| COMMERCE_CHAT_MAX_CONCURRENCY | 1–32，默认 4，繁忙时显式失败 |
| COMMERCE_EMBEDDING_ENDPOINT | 完整 Embedding 请求地址 |
| COMMERCE_EMBEDDING_API_KEY | Embedding 密钥 |
| COMMERCE_EMBEDDING_MODEL | Embedding 模型 ID |
| COMMERCE_EMBEDDING_DIMENSIONS | 向量维度，须匹配实际响应 |

Embedding 沿用已有独立连接/读取超时（5/30 秒），Milvus RPC deadline 为 10 秒。真实部署不要启用 `agent-model-test` 或 `knowledge-index-test`。

管理员登录后，在“知识与规则”点击“准备生效版知识索引”，或携带 CSRF 调用 `POST /api/admin/knowledge/active-index`。此流程读取当前发布快照、使用既有按版本/条目 ID 的幂等 upsert、逐条验证可检索后，将模型/维度/集合身份写入 `knowledge_release_indexes`。重启后由该记录恢复检索，不依赖进程内缓存。更换 Embedding 身份后重新执行；当前模型匹配的已准备索引优先于旧构建身份。候选仍使用其原始构建身份，不能借准备生效版索引绕过候选检查。

初始 V1 使用这一相同流程，无需临时插入向量。失败可重新执行，普通运营在索引不可用时仅能凭唯一发布精确别名继续查数。

## API

| 方法和路径 | 行为 |
| --- | --- |
| POST /api/admin/agent/conversations | 新建空会话；可传 initialConditions，日期为看板返回的实际 rangeStart/rangeEnd |
| GET /api/admin/agent/conversations | 当前用户最近 100 个会话 |
| GET /api/admin/agent/conversations/{id} | 当前用户会话及最近 100 个独立轮次快照 |
| POST /api/admin/agent/conversations/{id}/turns | question，1–1000 字 |
| POST /api/admin/agent/conversations/{id}/turns/{turnId}/retry | 对失败轮建立新轮；同一个原轮重复提交返回同一重试轮 |
| POST /api/admin/knowledge/builds/{version}/trial | 管理员候选试问；返回证据、参数、路由和同版试算 |

轮次 status 为 QUERY、EXPLAIN、CLARIFY、MISSING_DATA、RETRYABLE_FAILURE。0 是成功查询值，不能用作依赖失败结果。明细使用保存的版本和实际区间，通过已有 analytics/details 再检查当前权限。会话并发写入返回 409，其他用户会话返回 403。

## 确定性验证

隔离项目 `commerce-dataagent-task5-test`：MySQL 8.4、`milvusdb/milvus:v2.6.23`；发布 V1 及独立 K-* 候选。问答为 `TestAgentIntentModel`，Embedding 为 `test-hash-v1`、64 维，**均为替身**。本地 HTTP 假端点另行验证实际 ChatClient 协议和结构化转换。

PowerShell 从仓库根运行：

```powershell
$env:JAVA_HOME='C:/Users/wodoux/.jdks/jdk-21.0.13.1+2'
$env:Path="$env:JAVA_HOME/bin;$env:Path"
$env:COMMERCE_AGENT_IT='true'
.\backend\mvnw.cmd -f backend/pom.xml test
pnpm --dir frontend test
pnpm --dir frontend build
$env:COMMERCE_BROWSER_CHANNEL='chrome'
$env:COMMERCE_TEST_URL='http://127.0.0.1:18089'
$env:COMMERCE_TEST_PROJECT='commerce-dataagent-task5-test'
pnpm --dir frontend exec playwright test tests/browser/agent.spec.cjs --workers=1
openspec validate deliver-commerce-mvp --strict
```

MySQL/Milvus 集成测试需要隔离容器暴露 MySQL 13309、Milvus 19539；显式启用变量后运行真实映射与快照测试，默认单元测试会跳过这 5 项外部依赖用例。浏览器 AGT-08 会暂停并重启指定的测试 Milvus，验证真实 RPC 失败后的别名降级；只能对以 `-test` 结尾的隔离项目运行。其他交易/指标/知识验收顺序运行，避免样本相互影响。

| 验收 | 核对内容 |
| --- | --- |
| AGT-01 | 本周家居实付 ¥258，续问上周同期保留区间/品类/指标，当前与基期版本相同 |
| AGT-02/03 | 看板实际时刻继承；只看家居按天得到 ¥258 和 2 件；空白会话不继承 |
| AGT-04 | 退款解释取同版规则与字段证据，不经过查询节点 |
| AGT-05 | 销售额待澄清；只补指标保留日期；仅修改品类/分组不能跳过待补指标 |
| AGT-06/07 | 转化率缺访问数据；2020 空区间查询成功为 0 |
| AGT-08 | 真实 Milvus 中断：付款金额精确别名仍可查数；语义依赖问法可重试失败 |
| AGT-09/10 | 模型/数据库失败独立审计；失败不改变确认条件；重试保留原轮、原区间并幂等 |
| AUTH-03 | 顾客、运营 B 在模型/向量/经营查询前被拒；管理员候选路径单独鉴权 |
| 索引隔离 | 真 Milvus 版本/类型过滤、候选不进入普通问数、重开适配器仍能检索 V1 |
| Review | 已有指标后的澄清绕过、模型身份更换后选旧索引、支付误引退款字段，均补回归并修正 |

执行结果和最后任务状态见[实施计划](superpowers/plans/2026-12-11-deliver-commerce-mvp-tasks-5.1-5.4.md)。接手时已有 Java 分包迁移和其他未提交修改；本次保留，未混入提交，也未推送或合并。

最终结果：JDK 21 Maven 60/60（含真实 MySQL/Milvus 5 项和 ArchUnit 8 项）；Jest 4/4；Vue 两端构建通过；Chrome Playwright 四个文件共 11/11；auth、trade、analytics、knowledge smoke 全部通过；OpenSpec strict 验证通过。详细命令与输出日志保存在本任务本地检查点。首次综合浏览器运行因应用尚未就绪而首例连接失败，等待健康后整套重跑通过，未更改断言。

初始召回证据包括 V1 的付款金额别名（条目尾号 002，EXACT_ALIAS）、退款指标口径（005）和共享成功事件字段（006，FIELD_DEFINITION）；语义检索使用真 Milvus 和标注的 64 维测试向量按版本/类型过滤。家居样本的 ¥258、2 件以及完整 ¥318 已通过共享查询和页面核对。

## 执行取舍与审查

- 按用户要求在当前聊天内执行，只对核心/复杂行为严格 TDD，常规代码直接实现后验证；没有逐任务委派。
- 保留接手时的未提交分包调整。当前已是外部管理的隔离 worktree，创建任务分支并保留工作区，没有将原有修改混入提交。风险是接手者需要连同现有分包基线审查；本地保存基线补丁和文件清单以便区分。
- Windows 使用等效 PowerShell 检查点代替 POSIX 辅助脚本，保留账本和测试日志；不能依赖单独的提交历史恢复本轮进度。
- JDBC 明确使用 UTC，修正本机北京时间 JVM 下区间偏移 8 小时的问题；自定义部署 URL 需要沿用这一约束。
- 独立只读审查的三项发现均已补充失败回归后修正；支付引用退款专用字段的问题按财务口径准确性处理，没有留作可选优化。没有延期的小问题。
- 原有分包迁移不计作本轮审查问题；完整数据库中断时无法在同一数据库保存审计，不增加新的存储基础设施，不能声称该请求已有轮次快照。
- 缺真实模型配置时保留 5.4 未完成；成本是后续需要一次有凭据的真实模型验收。按用户授权保留当前分支，不推送、合并或展示重复的集成确认菜单。

## 原始记录：真实模型当时待验收

本次环境没有问答/Embedding 端点、模型名和密钥，不能填写真模型 ID 或以替身结果勾选 5.4。获得配置后需关闭两个测试 profile，准备当前发布索引，在真实 Milvus 实跑中文别名、字段口径近义问法及多轮追问，记录问答模型、Embedding 模型/维度、镜像、知识 ID/版本、结构化条件及手算金额。完整候选激活与跨发布在途一致性的最终验收仍属于 6.1。

## 真实模型验收结果（2026-12-11）

使用 DeepSeek `deepseek-flash` 问答、本机 Ollama `qwen3-embedding:0.6b`（1024 维）、真实 Milvus `milvusdb/milvus:v2.6.23` 和发布版 V1。Embedding 索引身份 `qwen3-embedding:0.6b@4c70c389-531`。所有金额均来自隔离库的 ¥318 固定样本，测试结束后只删除本次创建的样本交易。

| 实际问题 | 状态和核对结果 |
| --- | --- |
| 2026-12-09 的付款金额是多少？ | QUERY，`paidAmount`，精确别名 ID `00000000-0000-0000-0000-000000000002`；¥318，3 件；北京时间 12 月 9 日半开区间 |
| 只看家居，按天展开 | QUERY，沿用指标和实际区间，categoryId=1，groupBy=DAY；¥258、2 件 |
| 退款这笔钱算在哪个时间点？请解释统计口径。 | EXPLAIN，`refundAmount`；真实 Milvus 召回 V1 的 FIELD_DEFINITION ID `00000000-0000-0000-0000-000000000006`，未执行交易查询 |

真实调用暴露 DeepSeek 默认思考模式可能消耗输出上限，产生空正文；仅对 `api.deepseek.com` 增加 `thinking.type=disabled`，其他供应商参数不变。异常只记录类型，不记录供应商原始响应或凭据。对应回归测试、Graph 测试、ArchUnit 和 JDK 21 Maven 全量 61 项均通过。完整验收脚本为 [agent-live-acceptance.ps1](../scripts/agent-live-acceptance.ps1)，会向外部问答模型发送演示问题并产生 API 用量；运行前需启动隔离服务并按脚本配置端口。验收及 Maven 集成测试应串行运行，并使用干净隔离库，避免交易样本叠加。历史测试库原有交易已保留。

Ollama 原安装缺少运行库，已验证官方 0.35.1 包 SHA-256 并在 `D:/codex-tools/ollama-repair-0.35.1/runtime` 准备独立运行环境，模型仍使用原 Ollama 缓存。当前服务仅绑定 `127.0.0.1:11434`，本次后端在 Windows 本机运行并连接隔离数据库；Docker 容器内的 `127.0.0.1` 指向容器自身，不能直接使用该地址访问宿主机 Ollama。重启后可执行 `D:/codex-tools/ollama-repair-0.35.1/runtime/ollama.exe serve` 启动本地服务。

## 第六组验收结果（2026-12-11）

发布生效链路已实现：候选索引必须 INDEXED，先在候选自身向量集合中逐条检索可见性，再用候选版本跑代表性问法（QUESTION_EXAMPLE，缺失时回退 BUSINESS_ALIAS）并核对意图，随后对近 7 天同一条件做候选规则与生效规则的口径对账；全部通过后在单个 MySQL 事务内切换 `analytics_active_release` 指针并记录激活人与时间。任一步失败都保留旧指针、写入 `activation_error`，重试沿用同一候选版本与条目标识。候选版本的对账走管理员试算通道，因为正式查询会拒绝未激活版本。

| 验证项 | 命令与结果 |
| --- | --- |
| 后端单元测试 | JDK 21 `./backend/mvnw.cmd -f backend/pom.xml test`：70 项通过，0 失败，9 项真实依赖用例默认跳过 |
| 发布真实依赖用例 | 全新 `mysql:8.4` 隔离库 + 真实 Milvus：`ReleaseActivationMySqlMilvusTest` 4/4、`AgentMySqlMilvusTest` 5/5 通过 |
| 前端单元测试 | `pnpm --dir frontend test`：4/4 通过 |
| 浏览器验收 | Chrome Playwright，`COMMERCE_TEST_PROJECT=commerce-dataagent-task5-test`：`release.spec.cjs` 2/2；整套 5 个文件 13/13 通过 |
| 构建 | `pnpm --dir frontend build`、`mvn -DskipTests package` 通过 |

浏览器用例覆盖：E2E-01 支付后看板与带条件问数同取 ¥318、1 笔、3 件并打开授权明细，追问「只看家居」得 ¥258、2 件；E2E-02/6.3 发布改归属日期（`ORDER_CREATED_AT`）的 V2 后，同一 12-09 区间新查询与看板返回 0、12-08 返回 ¥318，发布前的历史轮次仍保存 ¥318、原区间与规则版本 V1，随后再次发布恢复原口径并重新得到 ¥318。发布失败路径由 `ReleaseActivationMySqlMilvusTest` 覆盖：向量不可见时指针仍为 V1 且原因可见，构建失败重试复用版本、恢复后成功激活。 在途发布由同文件 `inFlightTurnKeepsOldVersionWhenCandidateActivatesMidway` 覆盖：问数阻塞在知识召回时发布 V2，放行后该轮仍以 V1 完成并记为 QUERY，随后新轮次才使用 V2。

运行注意：`AgentMySqlMilvusTest` 的「本周」断言依赖库中只有本次批次样本；与浏览器交易用例共用同一隔离库时会被当日样本污染，需在干净隔离库重跑。`AGT-08` 会暂停并重启 Milvus，已在恢复阶段等待容器健康，避免后续浏览器用例在 Milvus 未就绪时检索失败。应用与集成测试应串行运行。
