# Agent 评测平台第 1 组验收

2026-12-17，分支 agents-eval，变更 add-agent-evaluation-platform，范围 1.1 与 1.2。仅当前主智能体顺序开发和自查，保留工作区既有修改，无 Git 提交。

## 已交付

- evaluation-worker/ 的 Python 3.12.14 工程及 uv.lock，Ragas 0.4.4、FastAPI 0.168.1、Pydantic 2.14.4、Uvicorn 0.58.0。uv 0.12.5 安装成功，实际导入 Faithfulness 成功。
- Python 严格协议、健康探测，以及 Java integration/evaluation 中的不可变请求响应和隔离解析器，两侧共享 protocol/v1-examples.json。
- 协议覆盖版本、严格类型、必要字段、重复键、大小、有限分数、状态与声明一致性、关联标识、未知嵌套字段和固定错误消息。拒绝携带凭据字段，异常不回显凭据值。
- V015 增量创建 8 张独立评测表，8 个 Lombok 实体及 MyBatis Mapper。独立版本、样本、运行、尝试、检索证据及评分关联，复合外键阻止跨版本/任务污染，唯一键防重复写入，外键保护历史引用。
- README 记录版本、命令、协议、状态和后续边界。根 .gitignore 仅追加 Worker 测试例外，Worker 内单独排除环境、缓存及 pyc，未改动用户已有忽略规则。

## 核心测试过程

协议测试先因缺少实现失败，随后复现 Java 小数版本转换及可空必需字段缺失仍被接受的问题，修正为严格拒绝。迁移测试先从 V014 升级但缺少新表而失败，新增 V015 后通过。中途修正测试 Lambda 局部变量以及 JSON 数字节点比较方式，无业务校验放宽。

## 验证

- JDK 21.0.13.1，在根目录执行 .\backend\mvnw.cmd -f backend/pom.xml "-Dtest=EvaluationScoreProtocolTest,EvaluationMigrationMySqlTest,PackageBoundariesTest" test。
- 定向验收显式设置 COMMERCE_BUSINESS_IT=true、COMMERCE_BUSINESS_MYSQL_PORT=13329，15 项通过，无跳过。包含 Java 协议 4、真实 MySQL 8.4 迁移/映射 1、架构 10。
- 真实迁移从 V014 临时随机 schema 升至 V015，Flyway validate 及重复 migrate 无待执行迁移。核对原商城账号/订单数量、同一数据集来源版本、各表读写、JSON/Instant/BigDecimal、重复写入、非法分数、非成功分数为空、删除引用保护及跨任务引用。
- uv run --directory evaluation-worker --locked pytest -q，23 项通过，包含共享样本、严格拒绝、异常脱敏与健康探测。
- .\backend\mvnw.cmd -f backend/pom.xml test，211 项中 151 通过，60 按环境条件跳过，无失败或错误。定向批次与全量存在重叠，不累计。
- openspec validate add-agent-evaluation-platform --strict 通过，相关改动 git diff --check 通过。

## 自查与边界

按 java-code-review 由主智能体自查，核对了本组 Java、Mapper、迁移、架构及严格输入边界，包含数据库和权限相关路径。未发现未解决的阻断问题。

本组尚无后台 API、发布业务服务、真实评分端点或任务执行器，按第 2 组与第 5 组继续实施。发布不可变规则由后续服务落实，当前 Mapper 无通用更新或删除操作。真实评分供应商、中文语义校准和 Linux 容器安装尚未验收。健康探测和协议通过不能代表真实 Ragas 评分已接通。

隔离测试通过独立 UUID schema 运行，结束后删除自身 schema。本轮仅启动 commerce-chat-sql-protocol-mysql-1，收尾恢复停止，不触碰其他服务与日常数据。openspec/ 仍被已有规则忽略。
