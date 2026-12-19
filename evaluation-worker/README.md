# Commerce Evaluation Worker

Worker 提供可安装的 Python/Ragas 工程、健康探测、严格 v1 评分协议和 `POST /v1/score` Faithfulness 口径解释评分。Java 侧通过 `RagasClient` 调用；完整任务编排、配置与 Compose 运维见 [评测任务编排、Worker 评分与运行配置](../docs/agent-evaluation-scoring.md)。

依赖固定为 Python 3.12.14、Ragas 0.4.4、FastAPI 0.168.1、Pydantic 2.14.4、Uvicorn 0.58.0、OpenAI 3.72.0、Instructor 1.18.0，开发依赖 pytest 9.2.0、httpx 0.29.0。uv.lock 锁定传递依赖及下载哈希，使用 uv 0.12.5 解析与安装。Python 精确版本见 .python-version。

版本来源见 [Ragas](https://pypi.org/project/ragas/0.4.4/) 和 [FastAPI](https://pypi.org/project/fastapi/0.168.1/)。本轮 Windows/Python 3.12.14 安装并实际导入 ragas.metrics.collections.Faithfulness。Linux 镜像构建与 Compose 服务在任务 5.3 验证。

从仓库根目录执行安装和契约测试。

```powershell
uv sync --project evaluation-worker --locked
uv run --directory evaluation-worker --locked pytest -q
uv run --directory evaluation-worker --locked python -c "import sys,ragas,fastapi,pydantic; from ragas.metrics.collections import Faithfulness; print(sys.version.split()[0],ragas.__version__,fastapi.__version__,pydantic.__version__,Faithfulness.__name__)"
uv run --directory evaluation-worker --locked uvicorn commerce_evaluation.app:app --app-dir src --host 127.0.0.1 --port 18229
```

健康探测 GET /health 返回 status、protocolVersion、ragasVersion、judgeConfigId、judgeConfigHash 和 judgeConfigured，不返回密钥或服务令牌。POST /v1/score 使用 protocol.py 的严格解析边界、Bearer 服务鉴权、有限超时和受控错误码，不将 Pydantic 原始 errors() 或供应商错误直接返回调用方。

## v1 评分协议

共享样本为 protocol/v1-examples.json，Java EvaluationScoreProtocolTest 和 Python test_protocol.py 读取同一文件。

请求必须显式提供 protocolVersion=1、runId、sampleId、attemptId、metricId=faithfulness、metricVersion=1、question、response、retrievedContexts、judgeConfigId。仅传服务器配置 ID，不传供应商 Key、数据库凭据或参考 SQL。Worker 不持有数据库连接、数据库驱动或凭据环境变量，参考查询只在 Java 侧受控只读 MyBatis 会话执行。response 可为空用于后续 N/A 判定，上下文至少一条。

响应保留完整关联键，增加 engineVersion、judgeConfigHash、status、score、reason、claims。judgeConfigHash 为 64 位小写十六进制摘要。SUCCESS 必须携带 0 至 1 的有限数值、SCORED 原因和声明支持列表，分数与支持声明比例差异不得超过 1e-9。NOT_APPLICABLE 使用 NO_CLAIMS 或 NO_RESPONSE，ERROR 使用 UNSUPPORTED_PROTOCOL、JUDGE_TIMEOUT、JUDGE_UNAVAILABLE、INVALID_OUTPUT。非成功状态必须显式 score=null、claims=[]。

协议拒绝未知字段、嵌套额外字段、重复 JSON 键、非整数版本、字符串数字、宽松布尔转换和 NaN/Infinity。JSON 正文最多 262144 UTF-8 字节，正文项最多 16000 Unicode 字符，上下文最多 64 条，声明最多 128 条。Java 额外提供 requireMatching 校验任务、样本、尝试、指标及协议关联。

解析异常不得回显载荷值。这个约束防止凭据字段进入协议，不保证可以识别自然语言正文中任意形式的秘密。后续评分服务仍须只返回明确选择的字段并使用受控错误码。

## 评分配置与 Docker

`COMMERCE_EVAL_WORKER_TOKEN` 为评分服务令牌；`COMMERCE_EVAL_JUDGE_CONFIG_ID`、`COMMERCE_EVAL_JUDGE_PROVIDER`、`COMMERCE_EVAL_JUDGE_MODEL`、`COMMERCE_EVAL_JUDGE_BASE_URL`、`COMMERCE_EVAL_JUDGE_API_KEY`、`COMMERCE_EVAL_JUDGE_TIMEOUT_SECONDS` 配置评判模型；API Key 只从环境读取，不入库、日志或健康响应。Judging 配置摘要与 Java 侧一致，修改模型或配置 ID 须同步 Java `commerce.evaluation.scoring.*`，否则评分失败为 `JUDGE_UNAVAILABLE`。

`src/commerce_evaluation/scoring.py` 使用 Ragas Faithfulness 两步提示管线返回声明支持依据；没有可评分内容返回 N/A，格式失败返回 `INVALID_OUTPUT`，供应商超时返回 `JUDGE_TIMEOUT`，依赖未配置或连接失败返回 `JUDGE_UNAVAILABLE`，非成功响应 `score=null`、`claims=[]`。

```powershell
uv run --directory evaluation-worker --locked pytest -q
$env:COMMERCE_EVAL_JUDGE_CONFIG_ID='judge-local-v1'
$env:COMMERCE_EVAL_JUDGE_MODEL='deepseek-chat'
$env:COMMERCE_EVAL_JUDGE_BASE_URL='https://api.deepseek.com'
$env:COMMERCE_EVAL_JUDGE_API_KEY=$env:DEEPSEEK_API_KEY
uv run --directory evaluation-worker --locked python scripts/calibrate_judge.py
```

2026-12-18 真实 DeepSeek 抽检三条中文口径得到完整支持 1.0、部分错误 0.3333333333333333、编造 0.0；局限见 `docs/agent-evaluation-scoring.md`。`Dockerfile` 使用 Python 3.12.14 和锁定的 `uv.lock` 构建非 root 容器，Compose 以 profile `evaluation-worker` 可选启动并配置健康检查与超时。

## 数据持久化边界

V015__agent_evaluation.sql 在现有库增量创建 8 张独立表。实体位于 domain/entity/evaluation，MyBatis 映射位于 mapper/evaluation，当前仅提供插入及按主键读取，审核与执行操作由后续任务补齐。

dataset_versions 的来源版本必须属于同一数据集，run_samples 同时归属对应任务和样本版本，attempts、retrieval_records、scores 通过复合外键防止跨任务引用。版本和报告引用采用限制删除语义。分数唯一键包含任务、样本、指标、指标版本和尝试，重复写入拒绝覆盖。评分错误和不适用不保存数值。

迁移测试创建带随机标识的独立 schema，从 V014 升至 V015，核对商城原表计数、逐表 MyBatis 读写、精确金额/时间/JSON、引用限制和非法值。测试账号仅用于本地隔离 MySQL，测试完成只删除其自身临时 schema。

```powershell
$env:JAVA_HOME="$HOME/.jdks/jdk-21.0.13.1+2"
$env:Path="$env:JAVA_HOME/bin;$env:Path"
$env:COMMERCE_BUSINESS_IT="true"
$env:COMMERCE_BUSINESS_MYSQL_PORT="13329"
.\backend\mvnw.cmd -f backend/pom.xml "-Dtest=EvaluationScoreProtocolTest,EvaluationMigrationMySqlTest,PackageBoundariesTest" test
```

本组不修改既有商城表，不为发布版本增加通用更新接口。发布不可变校验、后台权限和参考查询执行属于第 2 组及后续任务。
