# 受控检索 Implementation Plan

> 当前会话使用 Superpowers executing-plans，直接在 main 工作，按根目录 AGENTS.md 自查。

**Goal:** 完成 bound-sql-repair-and-retrieval 第 2 组，模型可申请一次同版补查。
**Architecture:** 在现有主图增加 executeRetrievalTool。先审核整批，按请求顺序暂存结果，只有可见增量才能原子合并并再次委派。
**Tech Stack:** JDK 21、Spring AI Alibaba Graph、MyBatis、Milvus、JUnit 5、Mockito。

## Global Constraints

路径相对 backend/src/{main,test}/java/com/commerce/dataagent。根目录 JDK 21 执行 .\backend\mvnw.cmd -f backend/pom.xml "-Dtest=相关测试类" test。保留用户工作区。仅复杂逻辑先写失败测试，单轮执行前修复留给第 3 组。

<!-- openspec-task: 2.1 -->
### Task 1: 审核整批
- [x] 在 domain/rule/sql/SqlToolPolicyTest 先验证非法工具、重复标识和参数、混入越权列、限额边界，再实现 SqlToolPolicy，校验阶段及请求键，不访问依赖。
- [x] 在节点测试中证明整批失败零分派，拒绝原因不暴露对象。

<!-- openspec-task: 2.2 -->
### Task 2: 补查业务知识
- [x] 在 service/sql/SqlKnowledgeService 复用精确别名与向量索引，同版回表按类型过滤，默认三条，最大五条。
- [x] 用服务测试核对四类知识、去重、错版、伪造 ID、正文来源和依赖失败。

<!-- openspec-task: 2.3 -->
### Task 3: 投影授权目录
- [x] 在 service/sql/SqlCatalogService 增加内存投影，仅使用本轮授权快照，按限定列及关联两端键裁剪。
- [x] 测试空列列表、限定列、隐藏关系、类型及目录合并上限，确认无业务数据访问。

<!-- openspec-task: 2.4 -->
### Task 4: 接入主图
- [x] 在 service/agent 下先写节点和图回归，覆盖两次生成一次召回、整批失败、无增量、二次申请、裁剪与预算。
- [x] 实现 ExecuteRetrievalToolService，复核权限和预算，顺序暂存，去重合并 12 表、150 列、24 文档，失败不提交增量。
- [x] 修改 config/AgentGraphConfiguration、DelegateSqlAgentService 和 SqlAgentService，首轮开放两个工具，回流关闭工具，复用裁剪上下文。只在新增证据后回流一次。
- [x] 在 JDK 21 验证工具、协议、图和相关集成测试，自查并运行 openspec validate bound-sql-repair-and-retrieval --strict 后同步 2.1–2.4。

## 验收记录

主智能体在 main 分支自查，JDK 21。采用测试模型与测试 Embedding，真实隔离 MySQL 13329、Milvus 19559。相关测试最终 Surefire 报告合计 54 项，失败、错误、跳过均为零。首次架构检查发现批次类放在 service 包顶层，改成节点内部类后复验通过。未调用真实大模型。

```powershell
$env:COMMERCE_BUSINESS_IT='true'
$env:COMMERCE_BUSINESS_MYSQL_PORT='13329'
$env:COMMERCE_TEST_MILVUS_PORT='19559'
.\backend\mvnw.cmd -f backend/pom.xml "-Dtest=RemoteSqlIntentModelTest,SqlAgentServiceTest,SqlLoopPolicyTest,SqlValidationServiceTest,AgentGraphTest,ChatAgentWorkflowTest,AgentHistoryProjectionTest,PackageBoundariesTest,ChatSqlAgentIntegrationTest,SqlAgentGraphTest,SqlToolPolicyTest,SqlRetrievalTest,ExecuteRetrievalToolServiceTest" test
openspec validate bound-sql-repair-and-retrieval --strict
```

本组在工具调用前后复核预算，超时丢弃结果、禁止继续分派或回流。底层依赖逐项传递超时仍由 3.4 覆盖。
