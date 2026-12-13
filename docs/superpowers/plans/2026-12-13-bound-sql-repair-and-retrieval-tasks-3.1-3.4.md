# 执行前 SQL 修复 Implementation Plan

> 按根目录 AGENTS.md 在 main 当前会话用 Superpowers executing-plans 执行，由主智能体自查。

**Goal:** 完成 bound-sql-repair-and-retrieval 3.1–3.4，允许同轮执行前一次安全纠错。
**Architecture:** 校验器在可证明的 AST 节点记录局部问题，完成安全、任务与同期检查后统一决定反馈。主图只允许 prepareSqlRepair 回到原委派一次，执行节点没有回边。
**Tech Stack:** JDK 21、Spring AI Alibaba Graph、JSqlParser、MyBatis、Milvus、JUnit 5。

## Global Constraints

下列路径相对 backend/src/{main,test}/java/com/commerce/dataagent。按根目录约定仅核心和复杂逻辑先写失败测试。验证使用 .\backend\mvnw.cmd -f backend/pom.xml "-Dtest=相关测试类" test。保留既有工作区，不改前端和数据库结构。

<!-- openspec-task: 3.1 -->
### Task 1: 六类错误与安全优先
- [x] 先在 service/sql/SqlValidationServiceTest 验证可纠错局部问题与未授权表列、危险语句、遗漏过滤混合时拒绝优先。
- [x] 在 domain/rule/sql 下由 SqlPolicy 和 PublishedMetricPolicy 直接报告结构化问题，SqlLoopPolicy 白名单控制资格。解析失败、来源不明和未覆盖错误关闭修复。

<!-- openspec-task: 3.2 -->
### Task 2: 原子校验和脱敏
- [x] 在 SqlValidationService.validateAll 内复用同版规则并分别校验本期、同期。测试同期失败的目标、错误优先级和有效整对返回。
- [x] 校验反馈仅用受控字段，上一份候选只保留必要结构，验证实参、异常和模型自由文本不会进入修复提示。

<!-- openspec-task: 3.3 -->
### Task 3: 一次性修复回边
- [x] 在 AgentGraphTest 和现有委派测试中覆盖同一候选排版变化、绑定变化、重复失败、工具重入、仅 SQL 零执行及最长路径。
- [x] 接入 ValidateSqlService、PrepareSqlRepairService、AgentGraphConfiguration 和 SqlAgentService，指纹覆盖主查与同期、参数和指标声明，清空旧结果，禁用修复阶段工具，验证保存一次。

<!-- openspec-task: 3.4 -->
### Task 4: 共享预算和执行上限
- [x] 用受控时间测试单轮 45 秒、收尾保留 1 秒、每条经营 SQL 最多 5 秒，验证同期失败丢弃部分结果且不回流。
- [x] 在委派、工具、验证和执行边界按单调时间扣减，将余额传至模型、Embedding、Milvus、MyBatis 和只读客户端，检查超时后无下一次调用。
- [x] JDK 21 运行相关验证和隔离集成，跨模块收尾做一次后端全量验证。自查、严格校验 OpenSpec，按通过结果更新本组。

## 验收记录

在 main 使用 JDK 21，主智能体自查。首次图回归暴露 JSON 往返丢失 LONG 类型，已按同一份校验通过的类型化参数恢复。只读连接测试适配隔离端口，取消探针只统计本账号其他连接，避免检查语句本身被计入。同期失败不向用户展示部分结果，保留真实完成的本期内部审计，符合既有测试契约。

- 后端默认测试共 194 项，138 项通过，56 项因条件开关跳过，零失败及错误。
- 隔离测试共 34 项全部通过，含默认跳过的 20 项集成测试，使用测试模型和测试 Embedding、真实 MySQL 与 Milvus。两次结果有重叠。未进行真实大模型评测。
- OpenSpec 严格校验通过。未执行第 4 组和第 5 组任务。

```powershell
.\backend\mvnw.cmd -f backend/pom.xml test
$env:COMMERCE_BUSINESS_IT='true'
$env:COMMERCE_BUSINESS_MYSQL_PORT='13329'
$env:COMMERCE_TEST_MILVUS_PORT='19559'
.\backend\mvnw.cmd -f backend/pom.xml "-Dtest=ReadOnlyQueryClientTest,ChatSqlAgentIntegrationTest,SqlAgentGraphTest,ExecuteRetrievalToolServiceTest,SqlDeadlineTest" test
openspec validate bound-sql-repair-and-retrieval --strict
```
