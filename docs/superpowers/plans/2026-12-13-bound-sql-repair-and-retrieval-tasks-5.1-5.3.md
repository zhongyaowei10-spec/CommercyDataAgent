# 有限 SQL 修复与补查集成验收 Implementation Plan

> 由当前会话按 executing-plans 顺序执行。

**Goal:** 对照 13 组场景和 9 条真实问法验证单轮上限、执行和落库语义。
**Architecture:** 通过真实会话服务驱动 Graph，以确定性模型和隔离数据库验证分支。用独立应用和真实模型复核线上协议及指标。
**Tech Stack:** JDK 21、Spring Boot、MyBatis、Mockito、MySQL、Milvus、PowerShell。
**Spec:** openspec/changes/bound-sql-repair-and-retrieval 与 docs/superpowers/specs/2026-12-13-sql-repair-and-retrieval-tools-design.md 第 6 节。

## Global Constraints
在 main 原目录执行。保留原有修改，避免操作日常库。仅复杂逻辑使用 TDD，日志不记录凭据。由主智能体自查。

## Review Focus
关注补查后修复上限、比较查询原子校验、失败泄露、重复保存、模型未触发分支与实测的区分。

<!-- openspec-task: 5.1 -->
### Task 1: 确定性路径
- [x] 对照第 6 节建立 13 行证据矩阵，定位缺口。检查 backend/src/test/java/com/commerce/dataagent/service/agent/ChatSqlAgentIntegrationTest.java 及模型替身。
- [x] 编排两项有效补查、错误时间字段、修复成功，断言 INITIAL → AFTER_TOOL → REPAIR，模型 3 次、工具 2 次、修复 1 次。按仅 SQL、普通、同期验证执行 0/1/2，逐轮核对路径、终止及保存一次。
- [x] 在隔离库开启 COMMERCE_BUSINESS_IT，运行 ChatSqlAgentIntegrationTest 及关联测试。若暴露核心缺陷先复现后修复。

<!-- openspec-task: 5.2 -->
### Task 2: 后端回归
- [x] 确认 java -version 为 21，在根目录执行 .\backend\mvnw.cmd -f backend/pom.xml test，核对 PackageBoundariesTest 与汇总结果。

<!-- openspec-task: 5.3 -->
### Task 3: 真实经营问法
- [x] 使用 scripts/chat-sql-live-acceptance.ps1 的九条基线，核对隔离端口、真实模型及索引身份，准备同版共享指标对照。
- [x] 在 docs/superpowers/reports/2026-12-13-bound-sql-repair-and-retrieval-acceptance.md 逐项记录结果、次数、工具增量、修复原因、耗时及未触发分支。自查并执行 openspec validate bound-sql-repair-and-retrieval --strict，仅同步通过的任务。

## 验收记录

已在 main 依次执行并由主智能体自查。详见[分支证据、真实问法和命令记录](../reports/2026-12-13-bound-sql-repair-and-retrieval-acceptance.md)。最长路径 3 次模型、2 次工具、1 次修复，三种模式分别执行 0、1、2 次。真实模型基线 9 项通过，未自然触发工具或修复。全量之后的测试变更单独定向验证。
