# PostgreSQL迁移7.1：Ollama修复及真实模型验收

Ollama修复完成，真实Embedding、Agent和Ragas链路已实际执行；本批质量状态INCOMPLETE；用户后续明确确认7.1按真实链路执行与如实记录完成，已勾选（22/22），不改变本批质量结论。在main分支沿用根目录AGENTS.md及原tasks.md；既有7.2验证复用，不修改原100题或历史成绩。仅操作本次commerce-pg-real-test隔离项目。

## 安装修复依据

本机Ollama CLI为0.40.21，lib下仅有快捷方式，缺少llama-server及配套运行库。模型清单在修复前已保存哈希快照，现有qwen3-embedding:0.6b模型不重下载。

官方来源：[Windows说明](https://github.com/ollama/ollama/blob/main/docs/windows.mdx)、[0.40.21发布](https://github.com/ollama/ollama/releases/tag/v0.40.21)。官方Windows ZIP已下载并按GitHub发布digest验证为fa72024c5efea1161a595d09838e045f2a100feb8ab0c01f4d5b3c9d92c64130；手工向安装目录提取运行库的命令被自动审批以blocked by policy拒绝，未执行安装写入。改用官方同版本OllamaSetup.exe标准安装流程，winget清单及GitHub发布均声明安装器SHA256为613c3d713a2b2e40a24782a96a36748260e147c847d7be2d38a1666752db5cd2，安装器SHA256实际一致，Authenticode为Valid、签名主体Ollama Inc.，通过标准静默安装完成同版本修复。第二次包含手工启动服务的命令也被自动审批拒绝；实际使用安装器已启动的现有服务完成验证，没有绕过拒绝执行手工服务启动。

## 本次固定评测范围

已准备独立PG18.7/pgvector0.8.7实例（15469）、Java应用（18100）和真实Python Ragas0.4.4 Worker（18249）。应用使用demo正式模型profile，不加载agent-model-test或knowledge-index-test；Worker与Java可达，Java与Worker实际评分使用一致的judgeConfigHash=2486659399401bbf270d44a78650780daaf95aa2941db33cdc82236c930c2884。已显式准备1024维表。

审核包evaluation/postgresql-v1/real-migration-review.json共12题：复用B06/B07/J01/J07/T02/B15/M09七条开发题，问题和标准值保持；另加两条口径解释、SQL_ONLY、缺数据和聊天分支。没有使用保留集。每条有参考查询的题目已通过独立commerce_reference只读身份核对原冻结行/类型/单位：537.00、3、1095.00、分组(1,7)/(2,4)、966.00、0以及SQL_ONLY参考537.00；这只是标准审核，不是Agent成绩，原始结果见同目录2026-12-21-postgresql-real-review.json。

业务知识标注按V1条目逐题审核；四项RAG主要解释BUSINESS/INITIAL/VECTOR来源，结构召回保留原始证据，不把业务标注套用后的结构分值当作结构质量结论。实际任务和评分如下。所有失败、N/A及旧尝试原样保留。


## 修复和运行环境实证

- Ollama API实际版本0.40.21，`lib/ollama/llama-server.exe`已恢复，原模型清单哈希逐文件一致，未重下或替换模型。
- qwen3-embedding:0.6b实际返回2条1024维向量，全部有限且非零；本次首次冷启动61261ms，随后一条热请求62ms。Java容器通过host.docker.internal可达本机Ollama。冷启动时间单独记录，不纳入Agent成功查询时延；运行前先预热，没有扩大Graph预算或增加自动重试。
- Java应用与生成模型均使用正式实现，生成模型deepseek-flash；Python Worker使用真实Ragas0.4.4与同一已配置模型作为评判，未使用测试profile/Embedding替身，也未将参考标准送入模型。
- PG18.7 + pgvector0.8.7，精确COSINE/EXACT，TopK=5；规则V1、目录PG-S1、Prompt CHAT-SQL-PG-PROMPT-3、种子golden-pg-v1、asOf=2026-12-12T04:00:00Z、Asia/Shanghai。完整冻结身份与业务/结构spaceId见原始报告/summary，旧Milvus成绩未迁移或重标。
- 平台任务在主控制库commerce运行，事实库commerce_eval_real封存。多轮另以同一Java应用顺序切换至该独立基线元数据/只读视图，使用evaluation固定业务时钟，保留同一规则和事实；没有另建服务架构或写入线上业务事实。多轮耗时使用客户端实际单调时钟，未将固定Clock生成的0ms当作性能结果。

## 真实RAG：只读检索批次run=1

12题中业务标注适用9题、审核无相关知识而N/A为3题，检索ERROR为0；以下仅对应BUSINESS|INITIAL|VECTOR，不合并精确别名或最终上下文，也不将业务知识标注算作结构质量标准。

| 指标 | 实际值 | 计算口径 |
|---|---|---|
| Recall@5 | 0.657407407407（65.74%） | 每题命中的等价知识组/审核相关组数，再对9题宏平均 |
| Precision@5 | 0.533333333333（53.33%） | 每题相关返回条目/实际返回条目数，再宏平均 |
| MRR@5 | 0.888888888889 | 每题首个相关条目排名倒数，再宏平均 |
| 必需知识齐全率 | 2/9=0.222222222222（22.22%） | 9道适用题中2道完整命中全部必需组 |

N/A不补0，原始distance、score=1-distance、排名及spaceId保留。检索已执行完成，但覆盖和必需知识完整性存在不足；不据此宣布RAG质量通过。

## 真实Agent：有效网络配置下run=3

宿主机原有HTTP/HTTPS代理为127.0.0.1:10808。初次容器未使用该出站代理，curl实测TLS超时，run=2的12题均意图不可用，完整失败报告保留为`2026-12-21-postgresql-real-full_agent-network-failure.json`。仅为本次容器加JVM HTTPS代理后，TLS校验保持开启，容器请求实际200；新建独立run=3，原run=2及成绩没有覆盖。传输修复没有改变模型、问题或标准，不作为模型优化提升。

| 题目 | 固定标准 | 首轮实际结果 |
|---|---|---|
| B06，12月9日实付 | 537.00元 | 537.00，匹配 |
| B07，12月9日支付订单 | 3单 | 3，匹配 |
| B15，空日期实付 | 0 | 0，匹配，未混同NULL |
| J01，总实付 | 1095.00元 | 1095.00，匹配；本题评分ERROR |
| J07，品类支付订单 | (1,7)、(2,4) | 同标准，匹配；各品类独立去重，不能相加当总订单数 |
| T02，本周实付 | 966.00元 | RETRYABLE_FAILURE，无结果；SQL_MODEL_FORMAT |
| M09，销售额歧义 | CLARIFY | CLARIFY |
| PG-CHAT | CHAT | CHAT |
| PG-EXPLAIN-PAID/REFUND | EXPLAIN | 均EXPLAIN，忠实度见下表 |
| PG-MISSING，转化率 | MISSING_DATA | MISSING_DATA |
| PG-SQL-ONLY | SQL_GENERATED且零经营执行 | RETRYABLE_FAILURE；SQL_GENERATION_UNAVAILABLE，零经营执行但未成功生成SQL |

- 应查询6题；执行成功5/6=83.33%，结果正确5/6=83.33%，保持原分母，不改成5/5。
- 全部12题执行尝试完成；行为符合10/12，端到端通过9/12=75.00%。基线ERROR=0，评分ERROR=1，整体qualityStatus=INCOMPLETE。
- 5条成功查询的Agent执行耗时：P50=2887ms，P95=4388ms，均值3350.2ms；P95采用inclusive线性插值，明确仅包含5条成功查询，不用该数据宣称总体SLA通过。
- 两个候选生成失败的首轮结果不清除，也未为了通过而放宽字段、口径、权限或协议校验。

## 真实Ragas：对实际Agent解释评分

| 题目 | 支持声明/总声明 | 实际Faithfulness |
|---|---|---|
| B06 | 4/4 | 1.0 |
| B07 | 2/3 | 0.666666666667 |
| B15 | 4/6 | 0.666666666667 |
| J07 | 2/3 | 0.666666666667 |
| 实付口径解释 | 1/6 | 0.166666666667 |
| 退款口径解释 | 0/6 | 0.0 |
| J01 | 无有效评分 | ERROR/JUDGE_UNAVAILABLE，不补0 |

6条SUCCESS评分的宏平均为0.527777777778；另1条ERROR、5条NO_RESPONSE而N/A。completionRate=1表示每条都有评分状态，并不表示12条都评分成功。问题、实际解释、模型实际上下文及任务条件进入评分，参考标准/标准金额不进入评分；经营数值正确与解释忠实度分开计算，不能把0.5278当金额准确率。

提出的一次显式重评分未执行：自动审批拒绝“切回控制库并发起重评分”的组合操作，返回原因仅为`blocked by policy`。没有改用其他路径绕过拒绝，也没有补分/覆盖原分数。本批仍保留INCOMPLETE。

## 真实多轮、投影与显式重试

详见`2026-12-21-postgresql-real-multiturn.json`和`2026-12-21-postgresql-real-explicit-retry.json`。

- 首问12月9日实付实际537.00；追问“只看家居，按天展开”首轮生成失败，categoryId=1及原历史仍保存。仅显式重试一次后实际417.00，retryOf及输出偏好保持。
- 销售额先澄清，补充“按实付”后实际537.00，沿用原日期。
- 独立SQL_ONLY实际SQL_GENERATED，返回SQL且无结果，直接从隔离审计核对executed_at非空数量为0；这证明分支可用，不替换run=3该题首轮失败成绩。
- RESULT_ONLY首轮失败，响应仍不含SQL/参数。仅显式重试一次后实际537.00，仍隐藏SQL/参数并保留偏好与retryOf；不将重试成功混入首轮6题正确率。
- 缺数据与口径解释分别实际MISSING_DATA、EXPLAIN。没有循环刷通过、自动业务重试或修改事实/标准。

## 结论、复验及交付

本机Ollama缺失运行文件已修复，真实Embedding→pgvector检索→正式ChatAgent/SqlAgent→只读经营查询→Java对账→Python Ragas链路已实际跑通。首轮质量仍有生成失败、召回不足、解释忠实度低与1条评分ERROR，未达到质量验收通过。用户后续明确要求完成并勾选7.1，因此按真实链路执行、结果可追溯和如实记录的任务完成口径勾选，进度22/22；不改写分数、失败记录或INCOMPLETE状态。本次仅更新完成状态，未同步主规格或归档。

后续复验应保留本次标准版本和首轮历史，针对T02/SQL_ONLY的生成失败、解释证据覆盖及JUDGE_UNAVAILABLE排查；得到明确授权后通过既有显式重评分/新批次记录新尝试。不得删除错误题、用重试成功替换首轮、改变预期值或降低权限/协议要求追求全通过。

复现使用现有prepare-evaluation-database/initialize-postgres/prepare-evaluation-baseline/prepare-pgvector-space显式入口，准备已审核包后通过后台发布；`scripts/agent-live-acceptance.ps1`传入实际DatasetVersionId/BaselineId/ManifestHash/AsOf/OutputFile。Docker连接本机模型使用可达的host.docker.internal地址；需出站代理时使用宿主机已有代理并保持TLS校验。真实Worker与Java的令牌、评判模型/配置摘要需一致；凭据继续通过环境提供，报告中没有API Key。

本次未修改生产Java、SQL策略、依赖版本或.env凭据；复用7.2已通过验证，未机械重跑无关全量。对本次审核包执行了实际只读参考核对，结果和指标生成过程见原始JSON；对环境隔离、正式模型profile、冻结身份、原始历史、分母和错误状态作主智能体自查。资源清理仅限本次隔离PG/应用/Worker；修复后的本机Ollama作为用户运行环境保留。


## 可追溯产物与保留状态

- `2026-12-21-postgresql-real-summary.json`：汇总、每题结果及实际冻结身份。
- `2026-12-21-postgresql-real-environment.json`：签名/包哈希、真实Embedding、Worker/模型身份与备份清单。
- `2026-12-21-postgresql-real-review.json`：逐题只读参考核对；审核包为evaluation/postgresql-v1/real-migration-review.json。
- `2026-12-21-postgresql-real-retrieval_only.json`：run=1完整检索报告。
- `2026-12-21-postgresql-real-full_agent-network-failure.json`：run=2出站网络故障原始报告。
- `2026-12-21-postgresql-real-full_agent.json`：run=3首轮真实Agent/Ragas报告，包含ERROR和失败题。
- `2026-12-21-postgresql-real-multiturn.json`、`2026-12-21-postgresql-real-explicit-retry.json`：直接会话首轮与一次显式重试，互不覆盖。

已停止commerce-pg-real-test应用和PG、核对PID/命令行后停止本次Worker；保留该项目停止状态容器及postgres-data卷，方便后续复核原任务，不删除历史。主控制库及固定基线还分别备份到本机.superpowers/pg-real-main-2026-12-21.dump和pg-real-baseline-2026-12-21.dump，备份SHA256见环境证据。修复后的本机Ollama由官方安装器启动并保留运行；约3.77GB临时安装包/ZIP已按哈希核对后删除，模型和安装文件保留。其他项目容器/卷、用户.env和Git分支未更动。

Docker本机覆盖示例（本次代理端口10808来自宿主机已有配置；按实际环境设置，保持TLS校验）：

```yaml
services:
  app:
    environment:
      SPRING_PROFILES_ACTIVE: demo
      COMMERCE_EMBEDDING_ENDPOINT: http://host.docker.internal:11434/v1/embeddings
      JAVA_TOOL_OPTIONS: -Dhttps.proxyHost=host.docker.internal -Dhttps.proxyPort=10808
```

本次真实Worker使用项目evaluation-worker/.venv在宿主机运行，Java访问host.docker.internal:18249；后续重评分须先启动匹配令牌/评判配置的Worker，再以控制库配置启动应用。当前停止的应用最后处于多轮测试的基线配置，不能直接把它当控制库入口；续评分应使用本机保留的.superpowers/pg-real-compose.json配置，其标准/结果仍在保留PG卷内。没有执行被拒绝的重评分操作。
