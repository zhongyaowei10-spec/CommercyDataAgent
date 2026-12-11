# Java 包职责整理计划

**目标**：落实用户确认的包职责规范，保持接口、数据库映射、权限、事务和调度行为不变。

**范围**：当前工作区执行，独立分支 `codex/package-boundaries`。不增加 Maven 模块或机械创建接口。

## 迁移映射

- `service/order`：CheckoutService、OrderQueryService、OrderLifecycleService、FulfillmentService。
- `service/analytics`：AnalyticsService；`service/knowledge`：KnowledgeDraftService、KnowledgeBuildService；`service/health`：DependencyHealthService。
- `domain/rule/analytics`：AnalyticsRules、AnalyticsTimeRanges、MetricCalculator。
- `integration/embedding`：KnowledgeEmbeddingModel、RemoteKnowledgeEmbedding、TestKnowledgeEmbedding；`integration/vector`：KnowledgeVectorIndex 与提取出的 MilvusHealthClient。
- `security`：AccountUserDetailsService、KnowledgePermissions，以及从 AnalyticsService 提取的 AnalyticsPermissions；`job`：KnowledgeBuildWorker。
- 测试随被测类型迁移；Controller、Mapper、配置和数据对象沿用现有目录。

## 执行与验证

- [x] 清理构建并确认原有 25 个测试通过。
- [x] 添加 ArchUnit 架构约束，确认旧结构不能通过。
- [x] 迁移包及引用，将任务编排移入 KnowledgeBuildService，HTTP 探测移入 MilvusHealthClient；保持原有事务与异常边界。
- [x] 补充构建成功、抢占和健康检查边界测试；同步 README 和 AGENTS.md。
- [x] JDK 21 清理构建，运行全部 Java 测试；在独立 Compose 环境运行迁移前后的基础、权限、交易、分析和知识构建验收。
- [x] 独立只读 review，处理问题后清理本次测试环境，报告验证结果。

## 检查重点

保留默认 Bean 名、Profile、Scheduled 配置及包内访问范围；远程索引构建不扩大数据库事务；保留 HTTP 超时、中断标记和降级语义。通过迁移前后相同验收断言核对行为，测试日志保存于临时验证目录。

## 验证记录

- 原有 25 个测试通过；迁移前完整 Compose、交易、分析与知识构建验收通过。
- 架构测试在旧结构下 7 项中有 5 项失败，能识别根包混放和远程协议依赖。命名约束仅检查顶层类，允许 Service 私有内部数据载体。
- 健康检查 5 个场景及构建任务 4 个场景先在原实现上通过，再迁移到新职责对应的测试包。
- 首轮新结构 JDK 21 `clean package` 成功，39 个测试通过；迁移后完整 Compose、交易、分析与知识构建验收全部通过。
- 补充提取分析权限检查，保留原角色、认证状态、调用顺序和异常消息；新架构约束在提取前因 Service 直接读取 SecurityContextHolder 而失败，提取后通过。
- 最终 JDK 21 `clean package` 成功，共 45 个测试通过，含 8 项架构约束和 5 个分析权限场景。
- 用户终端构建错误源于 JAVA_HOME 指向 JDK 11；PATH 中 java 为 Java 8。显式切换到已安装的 JDK 21 后 Maven 编译及打包成功，未降低项目 Java 版本或修改用户全局环境。
- 最终版本的基础、权限、SHOP-01–08、MET-01–07、CFG-01–05 及真实 Milvus 构建、版本隔离、失败重试验收通过；与迁移前各脚本成功断言一致。Embedding 使用显式测试实现，未重新验证生产远程模型。
- 完整只读 review 及权限提取的增量复核均未发现问题。本次隔离测试环境已清理。最终验证改用端口 18109，保留其他任务使用的 18089。
