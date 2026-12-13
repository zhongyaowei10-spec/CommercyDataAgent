# SQL 协议与单轮上下文 Implementation Plan

> 当前会话使用 Superpowers executing-plans，直接在 main 执行。

**Goal:** 完成 bound-sql-repair-and-retrieval 的 1.1–1.3，后续组再开启工具执行与修复。
**Architecture:** 保留 ChatAgent 入口和任务 v1，SQL 模型边界升级 v2。分离一次性准备与单次生成，JSON 可传递单轮状态。
**Tech Stack:** JDK 21、Spring AI、Jackson、JUnit 5、Mockito。

## Global Constraints

遵循根目录 AGENTS.md。路径相对 backend/src/{main,test}/java/com/commerce/dataagent。根目录使用 JDK 21 执行 .\backend\mvnw.cmd -f backend/pom.xml -Dtest=测试类名 test。只对核心逻辑先写失败测试。

<!-- openspec-task: 1.1 -->
### Task 1: 内部模型协议
- [x] 在 integration/chat/RemoteSqlIntentModelTest 添加 HTTP v2 成功与畸形响应，确认旧协议不能通过。
- [x] 调整 domain/dto/sql、domain/rule/sql/SqlProtocolRules、integration/chat 下 StructuredModelClient、RemoteSqlIntentModel 和 TestSqlIntentModel，验证工具参数分型、候选互斥、空证据和严格解码，保留历史兼容性。

<!-- openspec-task: 1.2 -->
### Task 2: 分离预检与调用
- [x] 扩展 service/sql/SqlAgentServiceTest，模拟两次使用有界上下文、一次初始召回及预检提前退出。
- [x] 在 SqlAgentService 拆出 prepareContext 和 generateOnce，复用原规则和裁剪后的目录，验证完整目录不进入模型。

<!-- openspec-task: 1.3 -->
### Task 3: 状态和预算
- [x] 先用 domain/rule/sql/SqlLoopPolicyTest 定义状态往返、计数上限、阶段与时间边界。
- [x] 为 domain/dto/agent/AgentRunState 增加三类 SQL 状态，在 service/agent/DelegateSqlAgentService 接入一次性任务初始化和单轮计数。未接入工具时禁止分派，避免临时上下文落库。
- [x] 运行上述测试及 SQL 校验、Graph、历史与架构相关回归，自查改动并严格校验 OpenSpec，按通过结果同步 tasks.md。

## 验收记录

JDK 21，COMMERCE_BUSINESS_IT=true，隔离 MySQL 13329、Milvus 19559，使用测试模型。下列相关测试全部通过，39 项，含集成测试 14 项，无跳过。主智能体自查通过。

```powershell
.\backend\mvnw.cmd -f backend/pom.xml "-Dtest=RemoteSqlIntentModelTest,SqlAgentServiceTest,SqlLoopPolicyTest,SqlValidationServiceTest,AgentGraphTest,ChatAgentWorkflowTest,AgentHistoryProjectionTest,PackageBoundariesTest,ChatSqlAgentIntegrationTest,SqlAgentGraphTest" test
openspec validate bound-sql-repair-and-retrieval --strict
```
