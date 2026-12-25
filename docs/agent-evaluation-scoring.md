# 评测任务编排、Worker 评分与运行配置

第 5 组交付 Faithfulness 评分 Worker、Java `RagasClient`、持久化评测任务服务、定时入口、管理接口及 Compose 可选 Worker。确定性 RAG 指标与经营对账规则见 [评测指标、参考查询与经营对账](agent-evaluation-metrics.md)。

## 评判配置冻结

Java 侧 `commerce.evaluation.scoring` 与 Worker 侧环境变量共同描述同一评判配置。Java 在创建任务时把评判配置身份、摘要、引擎版本、提示版本和模型写入 `EvaluationRunContext`，之后每次执行校验（`EvaluationBaselineRegistryService.verify`）和重评分都沿用冻结值，不使用当前配置覆盖历史任务。

冻结摘要 `judgeConfigHash` 为以下规范 JSON 的 SHA-256（键排序、UTF-8、无多余空格），不包含 API Key、Worker 令牌、传输地址和超时：

```json
{"configId":"judge-local-v1","engineVersion":"ragas-0.4.4","maxTokens":2048,"model":"deepseek-chat","promptDigest":"12155ecdf368c16b24f65a8e343d018b862fda9294abc7c5032f9ff704eccab0","promptVersion":"faithfulness-zh-v1","provider":"openai","temperature":0.0,"topP":1.0}
```

- `engineVersion` 为 `ragas-<已安装版本>`，锁定依赖为 Ragas 0.4.4。
- `promptDigest` 由实际使用的 Ragas `StatementGeneratorPrompt` 和 `NLIStatementPrompt` 渲染文本计算，提示模板变化会改变摘要。
- Java `EvaluationScoringProperties.judgeConfigHash()` 与 Worker `commerce_evaluation.config.judge_config_hash()` 计算结果一致，Java 测试固定核对默认模型 `deepseek-chat` 的摘要为 `4345c76c994dc86300e9c7df132abd4b9db08a412b891d0e14cfc20a57694d21`。
- Java 收到 Worker 响应后校验关联键、`engineVersion` 与 `judgeConfigHash`；不符返回 `JUDGE_UNAVAILABLE`，不会接受不同评判配置的结果。

Java 配置项（`application.yml` 或环境变量均可）：

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `commerce.evaluation.scoring.worker-url` | 空 | Worker 基础地址，例如 `http://evaluation-worker:18229`；为空时评分明确失败 |
| `commerce.evaluation.scoring.worker-token` | 空 | Worker Bearer 服务令牌，仅从环境或既有安全配置读取 |
| `commerce.evaluation.scoring.worker-timeout-seconds` | 30 | Java HTTP 总超时，1 至 120 秒 |
| `commerce.evaluation.scoring.judge-config-id` | `judge-local-v1` | 评判配置 ID，须与 Worker 一致 |
| `commerce.evaluation.scoring.judge-provider` | `openai` | 兼容 OpenAI 协议的评判供应商 |
| `commerce.evaluation.scoring.judge-model` | 空 | 评判模型名，须与 Worker 一致 |
| `commerce.evaluation.scoring.judge-engine-version` | `ragas-0.4.4` | Ragas 引擎版本 |
| `commerce.evaluation.scoring.judge-prompt-version` | `faithfulness-zh-v1` | 提示与评分协议版本 |
| `commerce.evaluation.scoring.judge-prompt-digest` | 固定 64 位摘要 | 对应 Ragas 0.4.4 提示模板摘要 |
| `commerce.evaluation.scoring.judge-temperature` / `judge-top-p` / `judge-max-tokens` | `0.0` / `1.0` / `2048` | 冻结采样参数 |

Worker 配置项：

| 环境变量 | 默认值 | 说明 |
|---|---|---|
| `COMMERCE_EVAL_WORKER_TOKEN` | 空 | `POST /v1/score` 必须携带 `Authorization: Bearer <token>`；未配置时评分返回 503 |
| `COMMERCE_EVAL_JUDGE_CONFIG_ID` | `judge-local-v1` | 评判配置 ID |
| `COMMERCE_EVAL_JUDGE_PROVIDER` | `openai` | OpenAI 兼容协议 |
| `COMMERCE_EVAL_JUDGE_MODEL` | 空 | 评判模型名；为空或缺少 Key 时评分为 `JUDGE_UNAVAILABLE` |
| `COMMERCE_EVAL_JUDGE_BASE_URL` | 空 | 评判模型服务地址；为空使用 OpenAI 默认地址，DeepSeek 示例为 `https://api.deepseek.com` |
| `COMMERCE_EVAL_JUDGE_API_KEY` | 空 | 评判模型 Key，仅环境读取，不入库、日志或健康响应 |
| `COMMERCE_EVAL_JUDGE_TIMEOUT_SECONDS` | 20 | 单题评判总超时，范围 1 至 120 秒 |

隐藏 `COMMERCE_EVALUATION_SCORING_*` 的 Java 环境变量映射到上表 `commerce.evaluation.scoring.*`；`COMMERCE_EVALUATION_RUNS_*` 映射到任务配置。

## Worker 评分端点

`POST /v1/score` 严格使用 1.1 的 v1 协议（`evaluation-worker/src/commerce_evaluation/protocol.py`）：

1. 校验 Worker 服务令牌；失败返回 401（未配置令牌返回 503），不触达评判模型。
2. 读取不超过 262144 UTF-8 字节正文，使用严格协议解码；畸形载荷返回 400，不回显输入、身份或密钥。
3. 使用 Ragas 0.4.4 `Faithfulness` 的两步提示管线：先拆分口径声明，再逐条判断上下文支持（NLI），返回 `SUCCESS`、`NOT_APPLICABLE` 或 `ERROR`。
   - 四项声明其中一项不支持时返回 `score=0.75`、`reason=SCORED` 和四条声明支持依据；
   - 响应为空返回 `NOT_APPLICABLE/NO_RESPONSE`，无声明返回 `NOT_APPLICABLE/NO_CLAIMS`，`score=null`、`claims=[]`；
   - 评判输出格式非法/无法解析返回 `ERROR/INVALID_OUTPUT`，供应商超时返回 `ERROR/JUDGE_TIMEOUT`，鉴权、连接或未配置返回 `ERROR/JUDGE_UNAVAILABLE`，非成功状态不携带数值；
   - 供应商调用设置 `max_retries=0`，单题总等待受 Worker 超时和 Java HTTP 超时双重约束。
4. Worker 只接收问题、口径解释正文、已选定最终上下文正文与评判配置 ID；不接收数据库凭据、商城数据、参考 SQL 或标准答案，也不执行 SQL。

`GET /health` 返回 `status`、`protocolVersion`、`ragasVersion`、`judgeConfigId`、`judgeConfigHash` 和 `judgeConfigured`，不返回模型 Key 或服务令牌。Compose 健康检查只探测该路径；健康不依赖商城或模型连通性。

## Java RagasClient

`integration/evaluation/RagasClient` 通过内网 HTTP POST `/v1/score`：

- 仅允许 `http`/`https` 且不带 URL 凭据的服务端配置地址；使用 Bearer 服务令牌；
- 请求先经 `EvaluationScoreProtocol` 严格校验，响应最大 262144 字节；
- 连接失败、非 200、鉴权失败、超时、格式错误、关联键不符、分数与声明比例不符、响应夹带未知字段均映射为受控错误码：`UNSUPPORTED_PROTOCOL`、`JUDGE_TIMEOUT`、`JUDGE_UNAVAILABLE`、`INVALID_OUTPUT`；
- Worker 返回的 `ERROR` 响应按原原因保存，不转成零分或通过；
- 不在异常、日志或数据库中回显响应正文、模型 Key 或 Worker 令牌。

对应测试：Worker `tests/test_scoring.py` 验证 3/4=0.75、N/A、格式失败、供应商超时、鉴权与有限超时；Java `RagasClientTest` 验证鉴权、协议拒绝、超时、响应上限、配置摘要与引擎版本不匹配。

## 真实评判模型抽检与局限

2026-12-18 使用 `deepseek-chat`（`https://api.deepseek.com`，Ragas 0.4.4，冻结配置摘要 `4345c76c994dc86300e9c7df132abd4b9db08a412b891d0e14cfc20a57694d21`）运行 `evaluation-worker/scripts/calibrate_judge.py` 抽检三条中文口径：

| 样本 | 口径解释与上下文 | 结果 | 声明支持 |
|---|---|---|---|
| 退款口径完整支持 | 退款按成功事件发生时间统计，区间按北京时间；上下文明确给出两条 | `SUCCESS`，1.0 | 2/2 支持 |
| 实付口径部分错误 | 回答“318 元、已支付、退款也计入”；上下文说明退款不计入且未给金额 | `SUCCESS`，0.3333333333333333 | 1/3 支持（“已支付订单”支持，“318 元”和“退款计入”不支持） |
| 转化率编造 | 回答转化率 25% 且来自访问日志；上下文说明转化率不可用 | `SUCCESS`，0.0 | 0/2 支持 |

局限：LangChain/Ragas 评判模型分数是辅助诊断，不是绝对真值；声明拆分粒度会影响分数（例如上下文未出现“318 元”时数值声明被判不支持）；同一回答在不同评判模型或提示版本下可能变化；本轮仅抽检单一供应商模型与三条中文样本，不能代表全量口径准确性，也不作为发布阻断。首版固定模型、提示与采样配置以便复现，并在人工抽检中校准中文口径。

## 持久化任务入口与生命周期

### API

所有接口位于 `/api/admin/evaluation/runs`，沿用管理员权限和 CSRF：

| 方法与路径 | 输入/结果 |
|---|---|
| `POST /runs` | `datasetVersionId`、`baselineId`、`baselineHash`、`asOf`、`topK`（1–20）、`mode`（`RETRIEVAL_ONLY`/`FULL_AGENT`）；202 返回 QUEUED 任务与进度 |
| `GET /runs?limit=20&offset=0` | 最近任务摘要与进度，limit 1–100 |
| `GET /runs/{id}` | 任务配置摘要、状态与进度（样本/最新评分计数） |
| `POST /runs/{id}/cancel` | 仅 QUEUED/RUNNING 可取消，返回 CANCELLED 任务 |
| `POST /runs/{id}/retry` | 显式重试非运行任务中未完成样本，保留旧尝试与已完成成绩，返回 QUEUED 任务（202） |
| `POST /runs/{id}/rescore` | 对已完成执行复用冻结证据重新评分，创建新评分尝试，不重跑 Agent |

输入校验失败返回 400 结构化 `issues`；资源不存在为 404；状态冲突为 409；基线与依赖不可用或入口停用为 503。任务列表/详情不暴露领取令牌、连接或秘密配置。

### 执行与状态

- 创建任务在短事务写入 `QUEUED` 和全部 `PENDING` 样本后立即返回，不调用模型或 Worker。
- `EvaluationRunJob` 定时调用 `EvaluationRunService.processNext()`；有限线程池默认并发 1（`commerce.evaluation.runs.concurrency` 1–4），每次只领取一个 `QUEUED` 任务，条件更新 `status='QUEUED'` 为 `RUNNING` 并写入运行实例令牌和租约；执行逐题顺序进行，模型与 Worker 调用始终在数据库短事务之外。
- 执行线程临时绑定任务发起管理员身份，以便复用真实隔离 Graph 与只读链路；HTTP 会话和其他线程上下文不受影响。
- 每题先创建新的 `EXECUTION` 尝试并执行真实检索/Agent；失败保存为尝试 `ERROR` 与样本 `ERROR`，不自动重试，继续后续样本。执行完成后再创建 `SCORING` 尝试：
  - 优先以答案口径说明 `calculation`（`EXPLAIN` 使用规则说明 `message`）作为评分正文，从该执行的最终业务上下文和规则快照构造 `retrievedContexts`（每个不超过 16000 字符、总量有界）；
  - 无可评分正文记录本地 `NOT_APPLICABLE/NO_RESPONSE`，无上下文记录 `NOT_APPLICABLE/NO_CONTEXT`；适用样本调用 Worker，记录分数、原因、`engineVersion`、`judgeConfigHash`、声明支持列表与执行尝试关联；
  - Worker 不可用、超时或格式失败记录评分 `ERROR` 与受控原因，`score=null`、`claims=[]`，不会伪造零分；任务仍可完成处理但 `qualityStatus=INCOMPLETE`。
- 评分唯一键包含任务、样本、指标、指标版本与评分尝试；重复响应只记录一次，迟到响应不能改写已取消或已结束的尝试。任务 `COMPLETED` 只表示处理结束；最终 PASS/FAIL/INCOMPLETE 质量结论由第 6 组报告服务按确定性指标与评分结果计算，当前任务行在完成时保守保持 `INCOMPLETE`。
- 任务状态：`QUEUED`、`RUNNING`、`COMPLETED`、`FAILED`、`CANCELLED`、`INTERRUPTED`。

### 取消、中断、重试与重评分

- **取消**：事务锁任务行，将 QUEUED/RUNNING 改为 CANCELLED，取消未完成样本及仍活跃（含评分中）样本/尝试；已完成样本与成绩保留。已发出的只读请求或 Worker 调用可自然结束，其迟到结果因任务已取消、尝试已终止而被丢弃。
- **服务中断**：领取令牌带运行实例前缀并周期性续租；启动时把旧实例遗留或租约过期的 RUNNING 任务标为 INTERRUPTED，未完成样本/尝试同步标记为 INTERRUPTED（`SERVICE_INTERRUPTED`），保留已完成成绩；运行中轮询也会回收租约过期的非本实例任务。进程重启不会自动重跑。
- **显式重试**：仅管理员显式调用；把 FAILED/INTERRUPTED/CANCELLED（以及存在未完成样本的 COMPLETED）任务重新置为 QUEUED，未完成/失败/取消样本重置为 PENDING，已完成样本保持；下次执行按 `MAX(attempt_no)+1` 创建新尝试，旧尝试与旧成绩全部保留，不重复计分。
- **重评分**：复用各样本最近一次已完成的执行尝试快照及冻结检索证据，只创建新的 `SCORING` 尝试并写入新成绩，不创建新的 `EXECUTION` 尝试、不调用 Agent；旧成绩保留，进度统计只显示每个样本最新评分尝试的状态。

## 报告与后台页面

逐题报告接口、可比批次判定及后台任务/报告/对比操作见 [评测报告 API 与后台使用说明](agent-evaluation-reporting.md)。

## Compose、停用与回退

`compose.yaml` 新增可选服务 `evaluation-worker`（profile `evaluation-worker`），构建 `evaluation-worker/Dockerfile`，仅容器网络暴露 18229 并提供带 timeout 的 Python 健康检查；`app` 不 `depends_on` Worker，`/api/health` 报告 Worker 配置启用状态，不探测评判模型可用性。Worker 关闭时商城、看板与 Agent 继续正常；对适用样本的评测评分会保存 `ERROR/JUDGE_UNAVAILABLE`。

启动或停止 Worker：

```powershell
# 在 .env 配置 COMMERCE_EVAL_WORKER_TOKEN、COMMERCE_EVAL_JUDGE_MODEL、COMMERCE_EVAL_JUDGE_BASE_URL、COMMERCE_EVAL_JUDGE_API_KEY
docker compose -p commerce-dataagent --profile evaluation-worker up -d --build evaluation-worker
docker compose -p commerce-dataagent stop evaluation-worker
```

Java 与 Worker 的 `JUDGE_CONFIG_ID` / `JUDGE_PROVIDER` / `JUDGE_MODEL` 必须一致，否则冻结摘要校验失败并明确标记 `JUDGE_UNAVAILABLE`。超时建议 Java 总超时大于 Worker 评判超时（默认 30 > 20 秒）。

停用评测入口（保留旧标准、任务记录与报告）：

```powershell
$env:COMMERCE_EVAL_RUNS_ENABLED='false'
```

入口停用后不再领取或执行任务，管理员创建/重试/重评分返回 503，读取既有数据集、任务与报告仍可用；也可直接不启动 Worker 或移除 `commerce.evaluation.scoring.worker-url`。回退时先停止任务执行（停用入口或停止 Worker/应用），保留 `evaluation_*` 表及历史标准与成绩，不删除业务数据；部署新版本遇到运行中任务按 INTERRUPTED 语义恢复，不自动重复调用模型。

PG环境需先按[部署说明](postgresql-deployment.md)显式初始化postgres和app，再启动可选Worker。恢复时保留标准和历史任务，停止app后逐库备份，不能认为主库dump包含独立基线。
