# CommerceDataAgent 实现技术栈

版本 v1.12 · 2026-12-23（商城购买流程第 1–7 组）

CommerceDataAgent 是从零构建的单商家实物商城。商城、经营分析与经营问数 Agent 部署为 **一个 Spring Boot 应用**，统一使用 PostgreSQL + pgvector 保存业务、发布版本与知识向量。PG 迁移第 1–6 组已完成基础环境、业务 SQL、交易/经营查询、Agent PG 受限执行、真实向量/知识发布及评测基线/报告验证；商城购买流程第 1–7 组补齐顾客账号会话、地址簿、本地图片、商品目录、持久购物车、限时预览/幂等结算、订单分页与配套备份恢复，并完成真实 PG 与浏览器验收。真实模型质量结论仍与商城硬验收分开记录。顾客端和管理端分别构建，随该应用同源部署。功能范围见[产品需求文档](product-requirements.md)。

## 1. 后端与 Agent

- **JDK 21 LTS，Maven 3.9.x。** 使用 Maven Wrapper 固定构建工具版本。
- **Spring Boot 4.1.3。** 使用 Spring MVC 提供 REST API，使用 Spring Security 管理登录、角色和业务资源访问。Spring Framework、Spring Security、PostgreSQL JDBC、Flyway、JUnit 和 Testcontainers 随 Spring Boot 4.1.3 的依赖管理解析版本。
- **MyBatis Spring Boot Starter 4.0.0**，坐标为 `org.mybatis.spring.boot:mybatis-spring-boot-starter:4.0.0`。应用层的 PostgreSQL 查询与写入统一通过 MyBatis Mapper，包括账号查询、顾客订单查询和数据库健康探测。库存预占、订单条件更新与经营汇总也使用参数化 SQL，由 Mapper 执行。
- **商品图片本地存储。** JDK 21 ImageIO 仅自带 JPEG/PNG/GIF/BMP/WBMP/TIFF，静态 WebP 解码使用固定版本 `com.github.gotson:webp-imageio:0.2.2`。业务层只依赖 `ImageStorage` 边界，唯一实现 `LocalImageStorage` 位于 `integration/storage`；数据库保存稳定资产身份，文件保存在应用目录外的独立卷。协议与权限见 [商品图片说明](product-media.md)。
- **Spring AI Alibaba 2.0.3.0 与 Spring AI Alibaba Graph 2.0.3.0。** 导入 `com.alibaba.cloud.ai:spring-ai-alibaba-bom:2.0.3.0`，引入 `com.alibaba.cloud.ai:spring-ai-alibaba-graph-core`。经营问数在同一 Spring Boot 应用内用 `StateGraph` 编排节点和条件边，图节点、会话和查询接口均在 CommerceDataAgent 内实现。
- **上游 Spring AI 2.0.3。** 模型客户端依赖与 Alibaba 版本对齐，通过 `org.springframework.ai:spring-ai-bom:2.0.3` 管理。`ChatClient` 用于图节点中的模型调用和结构化意图解析。
- **模型供应商与模型名称由配置决定。** 选择模型时，用项目的中文指标提问、歧义澄清和追问样例验证结构化输出。模型凭据由后端配置注入。

Spring AI Alibaba 2.0.3.0 的发布基线为 Spring Boot 4.1.3 和 Spring AI 2.0.3。参考仓库 DataAgent 的本地代码使用 Spring AI Alibaba 1.1.2.2，供参考的是其节点、条件路由与状态管理设计。 [Alibaba 发布说明](https://github.com/alibaba/spring-ai-alibaba/releases/tag/v2.0.3.0#dependency-alignment) · [Graph Core 依赖定义](https://github.com/alibaba/spring-ai-alibaba/blob/v2.0.3.0/spring-ai-alibaba-graph-core/pom.xml) · [MyBatis 兼容性](https://mybatis.org/spring-boot-starter/mybatis-spring-boot-autoconfigure/#requirements)

## 2. 前端

- **Node.js 24 LTS、pnpm 10.x。** 用 pnpm workspace 组织顾客端、管理端和共享 API 类型。
- **Vue 3.5.x、TypeScript 5.9.x、Vite 8.x。** 两端分别构建为静态产物。顾客端适配桌面和手机，管理端优先桌面。
- **Element Plus 2.x、Apache ECharts 6.x。** Element Plus 用于后台表格、筛选与表单。看板和问数共用图表与结构化数据展示组件。
- 前端初始化时将所选兼容补丁锁定到 `pnpm-lock.yaml`，并在项目配置中固定实际 Node.js 与 pnpm 版本。 [Node.js 发布周期](https://nodejs.org/en/about/previous-releases) · [Vite 文档](https://vite.dev/guide/)

## 3. 数据与交易

- **PostgreSQL 18.7 + pgvector 0.8.7。** PostgreSQL JDBC 42.7.14，Flyway 12.4.0 使用 `flyway-database-postgresql`。实际版本、固定镜像 digest、独立迁移账号与初始化命令见 [PG 部署说明](postgresql-deployment.md)。原 MySQL 脚本保留在非运行扫描的历史目录，新库以结构和种子初始化。商品目录查询使用有界分页与稳定排序，关键词按普通文本转义；后台自然日筛选按 Asia/Shanghai 转 UTC 左闭右开边界，旧 `/api/customer/catalog` 保留适配。
- 在同一业务事务中创建订单、保存商品与地址快照并预占库存。通过库存条件更新、订单状态条件更新和事件唯一键约束处理并发与重复事件。订单超时由 Spring 定时任务扫描，和主动取消共用关闭与释放库存逻辑。
- 新结算采用持久购物车（顾客级串行锁与条目修订）→ 10 分钟限时预览（冻结地址与条目修订、显式确认变价）→ 幂等提交（`(owner_id, idempotency_key)` 唯一与规范化摘要）。固定锁序 `accounts → checkout_submissions → checkout_previews → cart_items → categories → products → skus`，与目录/地址/购物车写入无反向依赖；订单、预占、移除选中条目、消费预览与幂等结果同事务提交。旧直接下单接口保留适配。详见[结算协议](storefront-checkout-api.md)。
- 支付和退款使用独立的成功事件时间。历史商品与品类按下单快照归属，金额使用 Java `BigDecimal` 和 PostgreSQL `numeric`。看板和问数使用同一生效版本的日期与指标定义。

## 4. 经营指标与知识维护

- **指标规则**由 PostgreSQL 保存为结构化定义。每项规则有稳定指标 ID，定义允许的数据集、字段、事件时间、类型、过滤、聚合和分组。求和、计数和去重计数由指标查询服务执行。涉及加减或比率时先算各自聚合结果，再按同一统计粒度组合。分母为零时返回无法计算。
- **管理员规则编辑器**使用获准经营字段目录，支持调整统计字段、计算规则和可用维度。服务器校验字段类型、统计粒度、可用关联、分组及指标依赖。查询服务把已校验规则映射到受控的 MyBatis 查询，运行时参数使用绑定值。
- **RAG 知识库**包含指标口径、业务别名、问法库和数据库字段口径。PostgreSQL 保存可编辑条目、发布快照及试问结果。口径说明引用已发布规则，字段条目保留物理映射、数据类型、枚举、单位与时间含义。问法记录预期结构化输入与路由，用于预览和回归。
- **共享查询**接受当前授权和已固定的规则版本。看板调用共享指标服务；Agent 经 SqlAgent 生成、独立校验和只读执行，使用同版指标、时间边界与明细筛选对账。派生指标的各项计算与同期对比始终使用同一发布版本。

## 5. 经营问数 Graph

后端以 Spring AI Alibaba Graph 的真实 `StateGraph` 条件边编排统一 ChatAgent：

1. loadContext 校验身份/归属，recognizeIntent 先识别聊天、业务解释、查数或明确生成 SQL。
2. resolveTask 确定输出优先级及条件补丁，仅业务分支固定规则、目录和 asOf。普通聊天不读生效版或检索。
3. CHAT 直接 composeAnswer；EXPLAIN 按需 retrieveKnowledge，引用同版口径。
4. QUERY/GENERATE_SQL 显式 delegateSqlAgent。SqlAgent 顺序同版知识和授权目录 RAG、独立角色模型生成，无查询或会话存储权限。
5. validateSql 独立完成分支、AST、参数、授权表列、结构化筛选和发布指标证明；只有需要结果时才 executeQuery。仅 SQL 仍须全部校验。
6. executeQuery 再次核对当前数据库身份、会话执行权和物理目录，在剩余总预算中调用独立只读凭据。同期比较的两个候选分别证明并共用预算。
7. composeAnswer → saveTurn 统一保存一次；仅结果的提问、历史及重试投影隐藏 SQL/参数/模型口径，内部审计保留。聊天版本可空，不写 SQL 审计。

新查询从当前生效版本解析和重算，包括对历史日期重新问数。历史回答从已保存的结果、图表数据、参数和规则版本读取。模型供应商和 Embedding 模型通过后端配置选择。

PG 目录为 `PG-S1`，查询契约为 `PG-SQL-1`，审计 Prompt 为 `CHAT-SQL-PG-PROMPT-3`。database/schema/dialect 显式贯穿任务与执行，时间使用 INSTANT 绑定，日分组指定 Asia/Shanghai。独立只读 MyBatis 会话核验有效授权，受总预算、5 秒单次截止及结果上限约束。PG 执行错误终止，不新增修复循环，详见 [Agent PG 查询协议](postgresql-agent-sql.md)。

## 6. pgvector 与知识发布

采用同一 PostgreSQL 实例中的 pgvector 0.8.7，通过 MyBatis Mapper/Provider 与 PG vector TypeHandler 绑定向量并执行精确余弦检索，沿用 Spring AI Embedding 接口，不引入 JdbcTemplate 存储路径。第 4 组已移除 Milvus SDK、外部健康探测及 shaded gRPC 依赖，截止时间使用线程内单调时钟。完整空间、初始化与恢复约定见 [pgvector 检索与知识发布](postgresql-vector-publication.md)。

业务、知识、授权查询及评测分 schema，并以独立角色控制权限。向量检索空间固定模型/端点摘要、维度、度量及算法身份，初始检索与 Tool 补查按版本、知识类型和 namespace 过滤。首版不创建 HNSW/IVFFlat，后续优化需独立质量及延迟证据。

保留候选冻结、每批20条 Embedding、稳定主键 upsert、全量计数/摘要及代表性问法验证，短事务复核生效指针、候选与目录身份后整体激活。模型调用在事务外，失败仍提供旧版，在途轮次固定旧身份。初始化准备 vector(64)/vector(1536)，其他维度由迁移 CLI 显式创建，应用无 DDL 权限。距离为余弦距离，score=1-distance，按 entryId 稳定排序。64维测试空间与真实模型分开，旧 Milvus 分数和阈值不移植。

## 7. 部署与验证

- **Docker Compose。** 一个 Spring Boot 应用容器、一个固定版本 PostgreSQL + pgvector 容器，以及可选 Python Ragas Worker。Spring Boot 同源提供两端静态页面和 API，开发时通过各端 Vite 服务代理到同一后端。图片另用独立 `media-data` 卷挂载到 `/var/lib/commerce/media`，与 PG 卷分开备份恢复。 [PG 部署与初始化](postgresql-deployment.md)
- **JUnit 和 Testcontainers。** 使用与部署同版本的 PostgreSQL 验证交易、经营、权限和 Graph；第 4 组增加真实 pgvector 持久化、隔离、批次中断恢复、发布完整性/竞争及停用/在途轮次验证。生成与 Embedding 的确定性模型替身不代表真实语义质量；各组报告区分通过、跳过及后续真实模型验收。
- **Playwright 1.x。** 执行模拟支付、看板与问数对账、管理员预览和发布规则、新查询重算及历史答案回看的端到端流程。验收样本见[需求文档](product-requirements.md)。

### Chat/SQL 轮次协议 v1

ChatAgent 为唯一入口；SqlAgent 接收类型化任务，只生成候选。UI 不传权限，后端独立校验。

| returnSql / returnQueryResult | 语义 |
| --- | --- |
| 均省略或 null | AUTO，文字 > 待澄清任务 > 默认 |
| true / false | 只生成并校验 SQL，不执行 |
| false / true | 执行，仅返回结果（历史同样隐藏 SQL/参数） |
| true / true | 显式两者，覆盖文字 |
| 单侧非 null、均 false、非布尔 | 400，模型前拒绝 |

普通查询默认两者，明确生成 SQL 默认不执行；文字冲突澄清。有效偏好记录 UI/TEXT/PENDING/DEFAULT。

SqlAgentService.generate 只顺序召回和生成，SqlValidationService 独立完成 AST、参数、结构化筛选和已发布指标证明。主流程专用 SqlExecutionService 调用独立只读连接；能力/目录准备归 SqlCapabilityService。移除从原问句推导指标/缺数据/初始表的语义正则。

主图：loadContext → recognizeIntent → resolveTask；聊天直接回复，解释按需 retrieveKnowledge，查询 delegateSqlAgent → validateSql →（需要结果时）executeQuery；所有可回答分支 composeAnswer → saveTurn。旧 mode 只保留历史读取，不指定新轮路线。

同版知识召回复用 SqlKnowledgeService，放在 sql 包避免 Agent 委派与召回形成服务包循环；数据库元数据由 Mapper 读取，远程向量/模型调用由 integration 完成。

### PG 评测运行契约（第5组）

Java通过MyBatis编排控制任务、冻结身份和数据对账；基线独立数据库隔离，元数据/Agent查询/参考答案为三个连接身份，事实封存。Python Ragas Worker 协议与版本不变，仍无数据库凭据。新审核资产位于 evaluation/postgresql-v1，100题和60/20/20分组保持；旧资产、旧成绩不重标。报告展示PG/种子/空间和原始distance，score=1-distance；不同引擎、维度、度量或算法不自动计算提升。实际配置与验收见 [运行说明](agent-evaluation-runtime.md)。

第6组运维入口：postgres-environment.ps1负责明确项目的初始化、逐库备份/空库恢复和精确PG卷重置；prepare-evaluation-database.ps1准备新评测库边界；remove-legacy-volume.ps1单独核验并移除精确旧卷，默认均为演练。默认app+postgres，可选Worker；无模型配置不影响商城和看板。配置、命令及失败/恢复说明见[部署文档](postgresql-deployment.md)。

第7组工程终验已验证真实PG/pgvector全量集成、前端、Worker及脚本；真实Embedding已修复并于12月21日完成实际评测，整体质量INCOMPLETE；用户已确认7.1按真实执行与如实记录完成，质量问题保留；见[真实结果](superpowers/reports/2026-12-21-postgresql-7.1-real-acceptance.md)。独立Ragas抽检结果与Agent质量分开记录，见[终验记录](superpowers/reports/2026-12-20-postgresql-group-7-acceptance.md)。仅测试classpath限制连接池与上下文缓存，生产Jar不包含这些测试配置。

### Agent 执行观测与可选导出

固定 Java OTel API 1.62.0（Boot 4.1.3 管理）与 Python `opentelemetry-api==1.46.1`，不改既有 Boot/AI/Graph/Ragas 版本；未引入与 API 1.62.0 不匹配的本地 SDK 1.43.0。默认启用本地关联与单行 JSON 日志，Langfuse OTLP/HTTP 元数据导出默认关闭并由 `LangfuseEndpointPolicy` 门禁校验；有界队列 512/批量 128/调度 3 秒/超时 2 秒/关闭 flush 3 秒，白名单发送前过滤，故障限频丢弃不阻断业务。跨语言以 W3C `traceparent` 关联 `RagasClient` 与 Worker，评分 JSON 协议不变。PG 追加 `V018` 可空 `trace_id` 与 `V019` 授权元数据审计；日志清理 14 天/每服务 1GiB、DEBUG 租约 24 小时，独立 `log-data` 卷。合成正文调试默认禁用，真实接收端保留/删除能力未验证。详见 [Agent 执行观测说明](agent-observability.md)。
