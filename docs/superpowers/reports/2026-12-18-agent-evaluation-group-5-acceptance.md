# Agent 评测平台第5组验收

2026-12-18，agents-eval 分支，范围为 add-agent-evaluation-platform 的 5.1、5.2、5.3。按 tasks.md 在原工作区顺序执行开发、验证和自查，未创建独立计划或子智能体。

## 交付

- `evaluation-worker/`：实现 `POST /v1/score` Faithfulness 口径解释评分与 `GET /health` 配置摘要；Ragas 0.4.4 两步提示管线返回声明支持依据。支持 3/4=0.75、无可评分内容 N/A、格式失败/供应商超时/依赖不可用受控 ERROR、Bearer 服务鉴权、严格协议、有限超时和正文上限；不返回伪造数值，不回显密钥或载荷。冻结评判配置包含配置 ID、Ragas 引擎版本、提示版本与摘要、模型、provider、采样参数；明文 Key 与令牌不入库、日志或健康响应。
- Java `RagasClient`：内网认证 HTTP POST，限制连接与整体超时、响应 262144 字节，复用 `EvaluationScoreProtocol` 严格校验关联键与分数声明一致性，核对冻结 `judgeConfigHash` 与 `engineVersion`；错误映射为 `UNSUPPORTED_PROTOCOL`、`JUDGE_TIMEOUT`、`JUDGE_UNAVAILABLE`、`INVALID_OUTPUT`。
- `EvaluationRunContext` 冻结评判配置并在创建任务时写入；`EvaluationRunService`、`EvaluationRunPersistenceService`、`EvaluationRunJob`、`EvaluationRunConfiguration` 与管理接口 `/api/admin/evaluation/runs` 实现 MySQL 条件领取、默认并发 1 的有限执行器、租约与运行实例令牌、逐题执行与评分、取消、启动中断恢复、显式重试和重评分。后台线程临时以任务发起管理员身份复用真实隔离链路；取消后迟到响应不会改写状态或写入成绩，重评分复用已完成执行证据不重跑 Agent。
- Compose 增加 profile 为 `evaluation-worker` 的可选 Worker、健康检查与超时/评判环境变量；`app` 不依赖 Worker 健康。完善 `docs/agent-evaluation-scoring.md`、`docs/agent-evaluation-runtime.md`、`evaluation-worker/README.md` 与 `.env.example` 的启动、停用入口、取消、重试和回退说明；新增 `evaluation-worker/Dockerfile` 与 `.dockerignore`。

## 验证结果

使用 JDK 21.0.13.1、Python 3.12.14（uv 0.12.5，锁文件同步并新增直接依赖 openai 3.72.0、instructor 1.18.0）。

- Worker 测试：`uv run --directory evaluation-worker --locked pytest -q`，33 项通过。覆盖 3/4=0.75 及声明依据、N/A、格式失败、供应商超时、依赖不可用、鉴权失败不触达评判、畸形/超限载荷不泄露密钥、健康配置摘要、无数据库驱动/字段及真实评判脚本。
- Java 定向单元：`RagasClientTest` 7 项通过（服务鉴权、有限超时、响应上限、协议与关联键拒绝、配置摘要/引擎版本不匹配、Worker ERROR 原样保留）；`EvaluationRunSecurityConfigurationTest` 2 项与 `EvaluationRunServiceTest` 6 项通过（管理员权限与 CSRF、输入校验、停用入口、FAILED 收敛、失败映射）。
- 真实 MySQL 任务集成 `EvaluationRunMySqlTest` 6 项通过：创建 QUEUED 与进度；顺序执行及评分落库；重复/并发领取仅单方成功且默认并发 1 不领取第二个任务；取消后迟到 Worker 响应被丢弃并保留已完成成绩；中断恢复标记 INTERRUPTED 后显式重试创建新尝试、保留旧尝试；重评分只新增评分尝试不重跑 Agent；Worker 不可用时评分为 `ERROR/JUDGE_UNAVAILABLE`、`score=null`、`claims=[]`；入口停用后拒绝新操作但保留既有任务读取。评分请求断言不包含参考答案或 Worker 令牌。
- 真实 MySQL/Milvus 回归：开启 `COMMERCE_BUSINESS_IT=true`、`COMMERCE_BUSINESS_MYSQL_PORT=13329`、`COMMERCE_TEST_MILVUS_PORT=19559` 运行定向 29 项全部通过，含既有 `EvaluationExecutionMySqlMilvusTest` 7 项与 `EvaluationReferenceMySqlTest` 1 项；定时轮询未再影响独立测试或产生调度错误。
- 后端全量：最终根目录执行 `.\backend\mvnw.cmd -f backend/pom.xml test`，306 项中 227 通过、79 按环境开关跳过，无失败或错误。各批统计有重叠，不累计。
- 真实评判模型抽检：使用 `deepseek-chat`（`https://api.deepseek.com`，冻结摘要 `4345c76c994dc86300e9c7df132abd4b9db08a412b891d0e14cfc20a57694d21`）运行 `scripts/calibrate_judge.py` 三条中文口径，得到完整支持 1.0（2/2）、部分错误 0.3333333333333333（1/3，数值声明因上下文无金额被判不支持）、编造 0.0（0/2）；结果与局限见 `docs/agent-evaluation-scoring.md`。
- `docker compose config --quiet` 通过；OpenSpec 严格校验 `openspec validate add-agent-evaluation-platform --strict` 通过；新增/修改文件尾部空白检查通过。

## 自查

按 java-code-review 由当前主智能体自查，检查权限与后台身份、评判配置冻结与秘密字段、HTTP 超时/响应上限、SQL 与状态事务、并发领取/续租/取消/中断/重试/重评分幂等、调度入口与架构边界。

自查发现并修复：`RagasClient` 增加测试构造器后缺少 `@Autowired` 导致 Spring 上下文无法启动；取消/中断发生在评分阶段时已完成执行样本未被标记为 CANCELLED/INTERRUPTED；周期恢复曾中断无租约的手工/历史 RUNNING 记录并干扰既有集成测试；恢复扫描可能误中断本实例活跃租约之外的旧任务已改为跳过本实例活跃令牌；评分写入改用唯一键冲突更新避免 `INSERT IGNORE` 吞掉约束错误；将基线校验移入已领取尝试的异常处理范围，使校验失败能收敛为尝试 ERROR；启动恢复事件移入服务使停用入口后仍能标记遗留任务；定时轮询捕获暂时数据库异常避免敏感堆栈刷日志；补充评分上下文体积上限与测试隔离。复查相关测试后无未解决阻断问题。

## 限制与剩余事项

- 任务 `COMPLETED` 仅表示处理结束，`qualityStatus` 当前保守保持 `INCOMPLETE`；最终 PASS/FAIL/INCOMPLETE 结论由第 6 组报告服务按确定性指标、对账和评分计算。
- 重评分接口为管理员同步调用，逐题调用 Worker 可能耗时较长；未扩大为异步任务表结构。
- 启动时按运行实例令牌把旧实例遗留 RUNNING 任务标为 INTERRUPTED，假定同一控制库只有一个活跃执行器实例；多实例部署需改用纯租约恢复策略。
- Worker 依赖 Ragas 0.4.4 的提示模板与两步评分方法，升级 Ragas 须重新核对并更新冻结提示摘要；真实评判仅抽检单一模型和三条中文样本，不宣称绝对真值。
- 本环境 Docker registry 拉取失败（EOF），未能实际构建/启动 Worker 镜像与执行 Compose 冒烟；已验证 `docker compose config`、Worker 进程级测试及 Java 端不可达 Worker 的明确失败路径，镜像构建留待可用镜像网络环境复验。
- 第 6 组报告 API/后台页面及第 7 组真实模型跨模块验收尚未实施。保持工作区既有未提交改动，本轮未提交 Git；本轮启动的隔离 MySQL 与 Milvus 容器已恢复停止。
