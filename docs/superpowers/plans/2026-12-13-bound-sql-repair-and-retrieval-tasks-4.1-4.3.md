# 会话、审计与输出 Implementation Plan

> 在 main 当前会话使用 Superpowers executing-plans，遵循根目录 AGENTS.md，由主智能体自查。

**Goal:** 完成 bound-sql-repair-and-retrieval 4.1–4.3。历史只读最终答案，显式重试沿用业务条件与 asOf，内部工作区限单轮使用。
**Architecture:** AgentPersistenceService 在保存事务内按字段白名单构建兼容快照，SqlAuditService 保留最终校验结果。AgentConversationService 对提问、读取历史和重试采用统一响应投影。
**Tech Stack:** JDK 21、Jackson、Spring、MyBatis、JUnit 5、Mockito、隔离 MySQL 和 Milvus。

## Global Constraints

路径相对 backend/src/{main,test}/java/com/commerce/dataagent。只在单一工作区操作，保留已有改动。复杂边界先写失败测试，简单调整直接自查。根目录用 JDK 21 执行 .\backend\mvnw.cmd -f backend/pom.xml "-Dtest=对应测试类" test。

<!-- openspec-task: 4.1 -->
### Task 1: 保存白名单与审计
- [x] 在 service/agent/AgentHistoryProjectionTest 捕获 insertTurn 实参，注入嵌套失败 SQL、工具参数、目录、指纹和反馈，断言原对象不变且快照只含认可字段及调用摘要。
- [x] 修改 AgentPersistenceService 保存投影，检查日志、SqlAuditService 及 mapper，保留最终 SQL/参数审计。用 ChatSqlAgentIntegrationTest 检查实际数据库快照和本期、同期序号 1、2。

<!-- openspec-task: 4.2 -->
### Task 2: 对外投影和兼容读取
- [x] 在 AgentHistoryProjectionTest 验证旧快照、回滚读取、三种输出偏好及失败状态。仅结果响应检查序列化正文，包含同期和嵌套渠道。
- [x] 调整 AgentConversationService.turnView，严格按成功状态和偏好填充 SQL 与结果。用 ChatSqlAgentIntegrationTest 检查即时、历史、重试投影。

<!-- openspec-task: 4.3 -->
### Task 3: 会话隔离和显式重试
- [x] 在 ChatAgentWorkflowTest 覆盖真实澄清、失败草稿、跨轮计数与身份检查。用隔离集成测试验证幂等、asOf、版本变化、历史不重算。
- [x] 检查重试恢复范围和权限、规则切换时的草稿处理。运行关联测试、自查并严格校验 OpenSpec，通过后同步本组任务。

## 验收记录

- 已在 main 完成自查。核心回归先复现了快照泄漏、失败提示原文落库及重试隔离问题。修复后架构检查通过，失败提示映射位于 domain/rule/agent。
- JDK 21，设置 COMMERCE_BUSINESS_IT=true、COMMERCE_BUSINESS_MYSQL_PORT=13329、COMMERCE_TEST_MILVUS_PORT=19559，执行 `.\backend\mvnw.cmd -f backend/pom.xml "-Dtest=AgentHistoryProjectionTest,ChatAgentWorkflowTest,ChatSqlAgentIntegrationTest,SqlAgentGraphTest,AgentGraphTest,ExecuteRetrievalToolServiceTest,PackageBoundariesTest,SqlExecutionServiceTest" test`，51 项通过，0 跳过。使用隔离 MySQL、Milvus 和测试模型及嵌入，验证实际快照、审计序号、响应投影、重试和历史版本。
- 默认环境执行 `.\backend\mvnw.cmd -f backend/pom.xml test`，198 项中通过 142 项，跳过 56 项，无失败或错误。与定向用例有重叠。
- `openspec validate bound-sql-repair-and-retrieval --strict` 及相关文件 git diff --check 通过。回滚兼容按旧读取字段模拟，未启动旧版服务。真实模型问法留待第 5 组。
