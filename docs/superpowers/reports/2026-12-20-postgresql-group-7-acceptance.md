# PostgreSQL迁移第7组验证记录

本组在main、当前主智能体顺序执行，遵守根目录AGENTS.md，复用tasks.md，不新建提案或计划。真实质量和确定性工程验证分别记录；本记录持续写入实际结果，未通过项不得勾选。

## 7.1 真实模型预检

- 已配置生成模型deepseek-flash。按项目客户端的base URL拼接规则调用chat/completions实际成功；首次直接POST base URL的404不认定为模型故障。
- 已配置Embedding为qwen3-embedding:0.6b、1024维，本机11434初始没有服务。仅启动本机已有Ollama serve后，确认模型文件存在；真实embeddings请求返回HTTP500，服务明确缺少llama-server运行文件，未下载模型或修改系统安装。
- 独立评判配置未填写，本次仅在子进程内复用已有聊天模型/接口凭据作为真实Ragas评判模型，不修改.env。评判证据单独记录，不冒充完整Agent质量。
- 因真实Embedding未就绪，RAG检索、完整Agent金额/分组/澄清/缺数据/SQL_ONLY与多轮质量链路不能验收；四项RAG、端到端经营准确率及模型时延不得用确定性替身、独立SQL或旧Milvus成绩填充。7.1保持未完成。

## 7.2 集成与专项自查

首次隔离PG全量执行失败，根因为Spring测试上下文缓存多个默认10连接的Hikari池，耗尽PG默认100连接槽（53300），后续上下文连带失败。新增仅测试classpath的application.properties将写池上限设2/minimum-idle=0，并以spring.properties限制缓存8个上下文及时关闭资源；生产连接参数、数据库max_connections、并发和事务契约不变。首次失败保留日志，不删除断言或跳过失败测试。修复后全量实际结果在下文补充。


## 最终实际结果

| 验证 | 实际结果 |
|---|---|
| 后端全量，JDK21/所有PG集成开关开启 | 370项：369通过、0失败/错误、1跳过，BUILD SUCCESS，1分33秒 |
| PG参考固定账本，独立commerce_reference | 实付1095.00、退款279.00、支付订单9，与固定标准一致；来源为黄金基线q_order_events和冻结区间，属于REFERENCE_SQL_ONLY，不是模型准确率 |
| 前端单元/两端build | 7套39/39通过，shop/admin构建通过 |
| 当前真实PG/打包应用浏览器 | 5/5通过：看板、失败重试、知识维护/权限、购物车；隔离项目18097/15459 |
| 统一Agent/工作区/评测API模拟页面 | 15+5项通过；这些证明界面协议和迟到/角色边界，不作真实模型证据 |
| Python Ragas Worker测试 | 33/33通过，一条上游langchain-community弃用提示，未修改依赖 |
| 评测资产/脚本测试 | 15/15通过；资产校验改为内存纯构造，不写工作区 |
| 运维目标守卫 | 2/2通过 |
| PG派生资产完整性 | 临时目录重新生成24份JSON/SQL，与现有派生文件文本逐一一致；根目录旧三份JSON与HEAD哈希一致 |
| 打包与配置隔离 | Maven package、Docker app构建通过；测试池/缓存properties不在BOOT-INF/classes生产包 |
| 真实运行器防伪 | 对compose.smoke.yaml的测试profile在业务/模型请求前明确拒绝，不创建质量报告 |

唯一跳过为ChatSqlMigrationUpgradeTest，保留旧MySQL V013→V014存量升级历史路径。此次迁移明确以PG重建种子而非移植MySQL history；不启动旧MySQL、不删除原测试，跳过不算通过。现有PG迁移、持久化、约束及旧会话投影由真实PG测试覆盖。

全量PG已执行基础角色/权限矩阵、资金库存一致性和竞争、字段/参数/JSON/numeric/NULL/UTC映射、SQL授权/错误/取消、有限模型/Tool/修复、pgvector精确距离及空间隔离、发布完整性/崩溃恢复/竞争/停用和在途旧轮次、隔离基线指纹/错源/漂移/事实封存、任务重复领取/取消迟到/中断/新尝试及重评分。模型与Embedding在这些确定性集成中显式使用替身，不与真实质量结果合并。

### 真实Ragas抽检（独立于Agent）

复用已有deepseek-flash作为评判模型，Ragas0.4.4，judgeConfigId=pg-real-judge-v1，实际配置摘要、声明与判定见[原始证据](2026-12-20-postgresql-group-7-evidence.json)。本次子进程未持有数据库凭据，未修改.env或将API Key写入报告。

| 固定校准样本 | 支持声明/总声明 | 实际Faithfulness |
|---|---|---|
| supported-refund-rule | 2/2 | 1.0 |
| partially-supported-paid-rule | 0/3 | 0.0 |
| unsupported-conversion-claim | 0/2 | 0.0 |

计算方式保持`支持声明数/可判定声明数`。三条均SUCCESS/SCORED；没有把含“318元”的无依据声明认定为经营数据正确。这里只验证真实评判链路对固定解释的判定，样本不是实际Agent输出、上下文不是本轮RAG召回，不能据此给Agent计算Faithfulness、RAG或端到端通过率。没有测量逐题真实Agent时延，相关字段为空。

### 本组自查和修复

按java-code-review由当前主智能体自查，没有分派子智能体。复核迁移已实施范围的Java、MyBatis映射、配置及验证证据，按根目录规范保留最小改动；本组没有修改生产业务规则、API、依赖版本或放宽SQL/权限校验。

1. 测试资源：复现53300连接槽耗尽后只调整测试classpath的池和上下文缓存，确认淘汰上下文及基线Runtime的PreDestroy关闭路径；实测连接占用19/100时仍有余量，修复后全量通过。没有提高生产连接或改并发/事务来掩盖问题。
2. 真实运行脚本：发现scripts/agent-live-acceptance.ps1仍硬编码旧MySQL/Milvus及固定PASS文字，改用已审核发布的评测集和现有Java任务/报告API；不新建/修改标准，不上传连接，不把完成当质量通过，不覆盖旧报告。按明确项目/工作目录核对容器并拒绝替身profile，实际负向验证通过。
3. 资产单测：Windows一次写入错误暴露generate_assets默认重写工作区。先以禁止Path.write_text的断言复现，再将默认改为内存构造，CLI显式传目标目录才生成。相关15项复验通过，24份资产与临时生成一致，没有重写原预期来消除差异。
4. L4专项：按实际角色和有效权限核对查询/参考/事实/控制隔离；检查交易原子性、幂等键/唯一约束、BigDecimal和左闭右开区间、候选完整性及短事务切换、冻结身份与基线漂移、取消/迟到结果和显式重试，以及精确项目/卷重置。各项有本次真实PG或第6组实际恢复证据，无未解决的工程阻断。旧成绩与N/A/ERROR语义保持原样。

本组后端全量通过后没有生产Java变化；后续只修脚本和资产单测，按约定仅复验相关项，没有再次无差别运行全量。

## 复现入口

本次PG集成容器commerce-pg-group7-it，任务标签migrate-to-postgresql-pgvector-group-7，端口127.0.0.1:15439，使用已固定PG18.7/pgvector0.8.7镜像digest。测试账号均为专用本机测试值。先由受控引导准备全局角色、commerce_agent_test/commerce_business_test的当前迁移/种子，以及commerce_foundation_test空边界，再执行：

```powershell
$env:JAVA_HOME="$HOME/.jdks/jdk-21.0.13.1+2"
$env:PATH="$env:JAVA_HOME/bin;$env:PATH"
$env:COMMERCE_POSTGRES_IT='true'
$env:COMMERCE_PG_BUSINESS_IT='true'
$env:COMMERCE_PG_AGENT_IT='true'
$env:COMMERCE_PG_VECTOR_IT='true'
$env:COMMERCE_PG_EVAL_IT='true'
.\backend\mvnw.cmd -f backend/pom.xml test
pnpm --dir frontend test
pnpm --dir frontend build
python -m unittest discover -s scripts/evaluation -p 'test_*.py'
python -m unittest discover -s scripts -p test_postgres_lifecycle.py
# evaluation-worker目录：.\.venv\Scripts\python.exe -m pytest -q
```

浏览器实测使用本次独立commerce-pg-group7-test项目、COMMERCE_TEST_URL=http://127.0.0.1:18097和对应COMMERCE_TEST_PROJECT，配置playwright.pg-smoke.config.cjs。API模拟配置为playwright.chat-agent.config.cjs和playwright.evaluation.config.cjs。相关日志保留在本机.superpowers/pg-group7-*，原始脱敏质量证据已写入仓库文档目录。

## 7.1剩余条件和回退

真实Embedding必须补齐Ollama缺失的llama-server运行文件，并验证1024维真实embeddings调用成功。Docker应用不能把127.0.0.1当作宿主模型地址，需按实际网络使用可达的host.docker.internal地址，并显式prepare-pgvector-space为1024维；不能混入64维测试空间。然后按原PG评测资产人工审核发布新标准，配置同一实际评判模型/摘要/令牌的Java和Python Worker，使用真实运行脚本采集两种模式及原标准题目的结果。原标准、失败题和分母保持，实际错答照实报告。

在以上条件满足前，Recall@K、Precision@K、MRR@K、必需知识齐全率、实际Agent金额/分组/澄清/缺数据/SQL_ONLY及追问质量、Agent Faithfulness与时延均未验收，不能标记7.1完成或归档。7.2工程验证已完成，可独立勾选。本组不安装/升级全局Ollama，不下载模型、不修改用户凭据、不清理旧环境。

收尾：7.2已勾选、7.1保持阻塞，总进度21/22。OpenSpec strict及diff检查通过；清理前集成库活跃业务查询为0。仅移除本次commerce-pg-group7-it容器/匿名卷，以及commerce-pg-group7-test的app/postgres、精确PG卷和空网络；本次临时启动的Ollama进程已按PID/可执行路径核对后停止，未修改安装或模型文件，原有其他服务保持。Docker构建缓存、本机日志及脱敏证据保留。未提交、推送、同步主规格或归档。
