# Agent 观测真实接收端续验

日期：2026-12-25。当前 main，主智能体顺序执行及自查，无子智能体。结论：**未全部验收，仍为 17/20，不归档**。本报告补充 2026-12-24 报告，不覆盖既有 Agent 质量成绩。

## 环境与真实结果

- 独立 Compose 项目 `commerce-observability-acceptance`，Web/Worker Langfuse 4.94.0，ClickHouse 26.3.62.3，独立 PostgreSQL 17、Redis 7、MinIO。非 Langfuse 镜像复用本机缓存；凭据及完整 Compose 仅在忽略目录 `.superpowers/`，不进入报告。Redis/MinIO 镜像未作为生产固定版本交付。
- `/api/public/health` 返回 HTTP 200、版本 4.94.0；项目鉴权实际匹配 `commerce-metadata-acceptance`。
- `/api/public/otlp/v1/traces` 实际 404；官方 `/api/public/otel/v1/traces` 可用。
- 缺少 resource 的 JSON 批次收到 HTTP 200，但查询表无记录；补 resource/scope 后查询到记录。Java 直连 HTTP/2 升级失败，强制 HTTP/1.1 后真实 exporter 测试通过，并在 `events_core` 查到 `graph.real_acceptance`。
- 使用真实临时 Java 应用在 8081 调用登录、创建会话、发送合成普通聊天，返回 `status=CHAT`，数据库轮次 traceId 已保存。此轮使用 HTTP/1.1 修复前的 Jar，未在 Langfuse 查到 Graph spans，因此不算 5.3 完成。
- Python 使用真实 create_app、默认 Ragas scorer 及评分协议（无固定 scorer 替身），HTTP 200、评分状态 ERROR（Judge 未配置）。真实 exporter 发送 1、丢弃 0，在 `events_core` 查到 `ragas.score`。尚未证明 Java CLIENT→Python SERVER 同 trace 的完整真实链路。

## 删除演练与阻断

仅发送不含正文的合成元数据，将观测时间设为 45 天前，使用 30 天门限。通过项目归属核验后调用官方 DELETE，返回受理；接收端 worker 执行删除，`events_core` 中该观测消失，但 `mc ls --recursive` 仍可列出其原始 OTLP JSON 对象。没有将删除受理、查询为空或时间夹具称为已等待 30 天或物理删除。

因此 5.2 未通过，6.3 依赖未满足。正文维持硬门禁 `BODY_EXPORT_NOT_READY`，没有发送任何正文，没有调整其他实例 TTL、桶生命周期、删除其他项目或清理业务审计。仍须核对固定版本原始事件对象生命周期，并在独立 debug 项目完成 7 天/清理失败停采/撤销到期/项目隔离验收。

## 改动与自查

Java/Python 元数据导出补 service resource、scope、v4 接收头；Java 明确 HTTP/1.1，模型调用增加静态 generation 类型。默认正文过滤规则不放宽。清理脚本增加接收端密钥所属项目核验，拒绝远端明文、URL 凭据、重定向；密钥可由环境变量传入，DELETE 成功改报 ACCEPTED，避免误报完成。

Java 自查范围限于本轮 exporter 和测试，检查发送前白名单、静态映射、超时/无业务重试、默认关闭与正文门禁；未修改业务 SQL、角色或数据库结构。既有大量未提交改动保持原状。本轮未执行新全量 Java 集成测试，未重新认定 7.2 完整验收。

## 验证与恢复

- Java：JDK 21，`mvnw.cmd -o -f backend/pom.xml test -Dtest=OtlpMetadataExporterTest`，启用受控真实接收端环境变量，5 项通过。新增资源/接收头回归先失败再通过；真实直连测试先失败再通过。
- Python Worker 观测、导出及跨语言协议相关测试 13 项通过（1 条第三方弃用提示）。
- 清理工具测试 5 项通过，包含项目身份缺失、其他项目清单、明文端点和无副作用 dry-run。
- 临时 8081 Java 进程及本轮隔离 Langfuse 服务停止，专属卷保留以便复核；生产 8080 商城和 PostgreSQL 保持运行。未部署本轮修复到生产 app 镜像。

官方依据：[v4 接入](https://langfuse.com/integrations/native/opentelemetry/migration-to-v4)、[删除保证](https://langfuse.com/docs/administration/data-deletion)。
