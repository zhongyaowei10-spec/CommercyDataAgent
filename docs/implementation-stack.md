# CommerceDataAgent 实现技术栈

版本 v1.4 · 2026-12-11

CommerceDataAgent 是从零构建的单商家实物商城。商城、经营分析与经营问数 Agent 部署为 **一个 Spring Boot 应用**，使用 MySQL 保存业务数据与发布版本，由 Milvus 存储经营知识向量。顾客端和管理端分别构建，首版随该应用同源部署。功能范围见[产品需求文档](product-requirements.md)。

## 1. 后端与 Agent

- **JDK 21 LTS，Maven 3.9.x。** 使用 Maven Wrapper 固定构建工具版本。
- **Spring Boot 4.1.3。** 使用 Spring MVC 提供 REST API，使用 Spring Security 管理登录、角色和业务资源访问。Spring Framework、Spring Security、MySQL Connector/J、Flyway、JUnit 和 Testcontainers 随 Spring Boot 4.1.3 的依赖管理解析版本。
- **MyBatis Spring Boot Starter 4.0.0**，坐标为 `org.mybatis.spring.boot:mybatis-spring-boot-starter:4.0.0`。应用层的 MySQL 查询与写入统一通过 MyBatis Mapper，包括账号查询、顾客订单查询和数据库健康探测。库存预占、订单条件更新与经营汇总也使用参数化 SQL，由 Mapper 执行。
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

- **MySQL 8.4 LTS、InnoDB、Flyway。** 使用 `flyway-mysql` 支持 MySQL 迁移。MySQL 同时保存商城交易、库存流水、问数会话与查询审计。
- 在同一业务事务中创建订单、保存商品与地址快照并预占库存。通过库存条件更新、订单状态条件更新和事件唯一键约束处理并发与重复事件。订单超时由 Spring 定时任务扫描，和主动取消共用关闭与释放库存逻辑。
- 支付和退款使用独立的成功事件时间。历史商品与品类按下单快照归属，金额使用 Java `BigDecimal` 和 MySQL `DECIMAL`。看板和问数使用同一生效版本的日期与指标定义。 [MySQL LTS 版本说明](https://dev.mysql.com/doc/refman/8.4/en/mysql-releases.html)

## 4. 经营指标与知识维护

- **指标规则**由 MySQL 保存为结构化定义。每项规则有稳定指标 ID，定义允许的数据集、字段、事件时间、类型、过滤、聚合和分组。求和、计数和去重计数由指标查询服务执行。涉及加减或比率时先算各自聚合结果，再按同一统计粒度组合。分母为零时返回无法计算。
- **管理员规则编辑器**使用获准经营字段目录，支持调整统计字段、计算规则和可用维度。服务器校验字段类型、统计粒度、可用关联、分组及指标依赖。查询服务把已校验规则映射到受控的 MyBatis 查询，运行时参数使用绑定值。
- **RAG 知识库**包含指标口径、业务别名、问法库和数据库字段口径。MySQL 保存可编辑条目、发布快照及试问结果。口径说明引用已发布规则，字段条目保留物理映射、数据类型、枚举、单位与时间含义。问法记录预期结构化输入与路由，用于预览和回归。
- **共享查询**接受当前授权和已固定的规则版本。看板和 Graph 调用同一服务，使用相同的指标、时间边界与明细筛选。派生指标的各项计算与同期对比始终使用同一发布版本。

## 5. 经营问数 Graph

后端以 Spring AI Alibaba Graph 的 `StateGraph` 编排下列七个节点。每轮开始时固定一个发布版本，在进程内完成路由与指标查询。

1. **加载上下文**。校验后台权限和会话归属，读取看板初始筛选、确认条件及待澄清草稿。会话 ID 与本轮运行 ID 分别管理。
2. **召回经营知识**。用当前问题和必要的会话条件匹配别名，再用 Embedding 模型结合 Milvus 召回口径、字段和问法。图状态保留条目 ID、来源和版本。
3. **解析意图**。通过 Spring AI `ChatClient` 把提问映射成类型化参数。模型输出候选指标、时间、筛选、分组和对比方式，由应用明确本轮要新增或覆盖的条件。 [Spring AI 结构化输出](https://docs.spring.io/spring-ai/reference/api/structured-output/converters.html)
4. **校验与路由**。Java 确认参数满足规则及授权，按北京时间解析区间。条件明确时走查询，单纯解释口径时走知识回答。歧义、数据缺失及可重试错误传入答案节点。Milvus 超时时，唯一有效的精确别名继续执行，依赖缺失证据的问题进入澄清或重试。
5. **执行查询**。在同一进程调用经营分析服务，使用本轮固定的规则版本和当前授权范围取得结构化结果。查询设置超时和行数上限，区分零记录和执行失败。
6. **组装答案**。从查询结果生成数值、ECharts 图表数据与明细入口，从召回证据生成口径引用。答案展示实际使用的范围、条件、版本和数据更新时间。打开明细时重新检查访问权限。
7. **保存本轮**。MySQL 保存对话快照、状态、审计和下一轮需要的条件。成功查询更新确认条件，澄清保存待补参数，失败保留重试参数。模型调用使用独立有界执行器及超时。

新查询从当前生效版本解析和重算，包括对历史日期重新问数。历史回答从已保存的结果、图表数据、参数和规则版本读取。模型供应商和 Embedding 模型通过后端配置选择。

## 6. Milvus 与知识发布

采用 **Milvus 2.6.23 Standalone** 存储知识向量，通过 **`org.springframework.ai:spring-ai-milvus-store:2.0.3`** 手动配置接入，Milvus Java SDK 为 **2.6.21**。Spring AI Store 负责检索；构建使用 SDK 对稳定文档 ID 执行 upsert，避免重复提交或失败重试产生重复向量。集合按模型标识及维度隔离，模型标识包含服务端点摘要，凭据不进入快照。 [Spring AI Milvus 接入](https://docs.spring.io/spring-ai/reference/api/vectordbs/milvus.html) · [Spring AI 2.0.3 依赖版本](https://github.com/spring-projects/spring-ai/blob/v2.0.3/pom.xml#L254)

第 4 组通过配置的 OpenAI 兼容 Embedding 接口生成向量，使用连接和读取超时。候选构建在 MySQL 持久化为 QUEUED、BUILDING、INDEXED 或 FAILED，工作器通过租约和令牌恢复任务；候选不允许通过普通看板接口读取。根目录 `.env.example` 列出端点、模型、密钥和维度配置。集成测试显式启用 `knowledge-index-test`，使用确定性向量连接真实 Milvus；真实模型中文语义召回在第 5.4 组验收。

- **检索数据**。精确别名从 MySQL 的发布快照读取。Milvus 保存向量及条目 ID、知识类型、发布版本和 Embedding 模型标识，检索按本轮发布版本及允许的知识类型过滤。向量记录限定为已配置的经营知识，业务订单和顾客隐私字段由服务端交易数据接口管理。
- **发布构建**。提交发布时在 MySQL 固定候选规则与知识快照和构建状态。后台任务按版本写入 Milvus，验证指定版本的可检索结果，并验证代表性问法和新旧口径对账。失败记录原因，重试沿用候选版本及稳定条目标识。
- **激活与恢复**。候选校验通过后，在 MySQL 切换生效版本。看板读取同一规则发布指针，Graph 每轮固定该版本用于检索、校验和查询。构建失败期间继续服务上一生效版。旧向量保留至引用该版本的进行中查询结束。重启后按 MySQL 中的生效版本恢复读取，被停用条目不进入新版本的检索范围。

## 7. 部署与验证

- **Docker Compose。** 一个 Spring Boot 应用容器、一个 MySQL 8.4 容器，以及 Milvus Standalone 及其所选发行包的配套服务。Spring Boot 同源提供两端静态页面和 API，开发时通过各端 Vite 服务代理到同一后端。 [Milvus Standalone 部署](https://milvus.io/docs/install_standalone-docker-compose.md)
- **JUnit 和 Testcontainers。** 用与部署同系列的 MySQL 验证库存竞争、重复通知、跨日退款和经营对账。用模型替身验证 Graph 的查数、口径解释、澄清、无数据、失败及权限行为。对 Milvus 运行真实的版本过滤、激活可见性、失败重试和停用回归。
- **Playwright 1.x。** 执行模拟支付、看板与问数对账、管理员预览和发布规则、新查询重算及历史答案回看的端到端流程。验收样本见[需求文档](product-requirements.md)。
