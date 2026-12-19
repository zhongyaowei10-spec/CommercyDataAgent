# Agent 评测平台第 2 组验收

2026-12-17，agents-eval 分支，范围为 add-agent-evaluation-platform 的 2.1、2.2、2.3。按 tasks.md 在原工作区顺序执行，未创建独立计划或子智能体。

## 交付

- EvaluationDatasetService、管理员 Controller、输入 DTO、响应 VO、字段校验规则及 MyBatis 扩展，支持有界列表、草稿单题维护、原子导入、预检、完整校验、审核发布、复制新版本与草稿删除。
- 管理员权限在安全过滤链与服务入口双重检查，沿用会话和 CSRF，字段错误返回受控 ProblemDetail。参考答案不进入生成模型或业务向量索引。
- 版本行锁、数据集版本号分配锁、内容摘要前置条件、DRAFT 条件更新保护并发。摘要对 JSON 键规范化，避免数据库 JSON 排序导致伪冲突。历史版本引用删除失败返回409并回滚此前的样本删除。
- 新口径复制保留旧标准及全部既有复核项，追加 RULE_VERSION_CHANGED。须显式审核知识版本、参考答案及查询后发布，记录来源、原因、审核人和时刻。
- scripts/evaluation/admin_import.py 转换全部100题为8个分组，保留稳定 ID、60/20/20分组、数据模块、原始完整契约和冻结参考结果。校验案例、原 SQL 与数据摘要，字符串常量转为绑定参数，不执行 SQL，不调用模型或索引。
- API 和字段说明见 docs/agent-evaluation-datasets.md。后台页面仍在第6组。

## 验证

使用 JDK 21.0.13.1，隔离 MySQL 13329，测试创建并清理自身随机 schema，不改日常商城数据。

最终定向命令开启 COMMERCE_BUSINESS_IT=true、COMMERCE_BUSINESS_MYSQL_PORT=13329，以及 COMMERCE_EVAL_ADMIN_IMPORT_PATH 指向先行转换的 .superpowers/eval-admin-import.json。

```powershell
python scripts/evaluation/admin_import.py --output .superpowers/eval-admin-import.json
.\backend\mvnw.cmd -f backend/pom.xml "-Dtest=EvaluationDatasetRulesTest,EvaluationDatasetServiceTest,EvaluationDatasetMySqlTest,EvaluationSecurityConfigurationTest,EvaluationMigrationMySqlTest,PackageBoundariesTest" test
python -m unittest discover -s scripts/evaluation -p 'test_*.py'
```

- Java 最终定向25项，包含字段规则5、服务权限2、真实MySQL事务和导入5、HTTP过滤链2、既有迁移回归1及架构10，全部通过，无跳过。
- Python 评测脚本12项通过，包括新增转换4项，校验固定账本1095元、原契约和分组不丢失、字面量绑定及摘要不符拒绝。
- 本轮后端全量 .\backend\mvnw.cmd -f backend/pom.xml test，共224项，159通过、65按环境开关跳过，无失败或错误。全量之后自查补充并修复等价组一致性规则，最终定向25项重新通过，未重复无关全量。各批统计重叠，不累计。
- OpenSpec 严格校验与相关文件空白检查通过。

## 核心回归与自查

核心规则和服务测试先复现缺少实现，真实测试验证导入中途失败整批回滚、过期摘要不能覆盖、并发发布仅一项成功、旧标准保留及依赖草稿删除失败回滚。最后自查复现必需组跨两个相关概念会误归类的问题，补充回归后收紧为同一等价组。

按 java-code-review 由当前主智能体自查 Java、Mapper、权限、事务、锁顺序、引用和错误处理，包含数据库、并发与安全参考项。自查修正了复制时原复核项可能被覆盖、历史引用冲突映射及测试配置隔离问题，最终未留阻断缺陷。

## 限制与后续

- 100题均保留在转换包中，98题通过静态预检，A07/A08 的 CTE 查询仍不被现有严格策略接受。没有放宽 SqlPolicy 或丢弃坏题，整批含失败项会拒绝，需要人工改写审核或显式选择通过预检的子集。
- 所有转换题都带 LEGACY_IMPORT_REVIEW；默认精度2、HALF_UP是待审核建议，另带 ROUNDING_REVIEW。多轮/故障案例保留完整 sourceCase，并带专项待复核标志，不能由导入宣称专项 Agent 评测已完成。
- 本组是标准维护和持久化验收，没有运行真实生成或评判模型。未发布的草稿允许缺少完整执行标准，发布前必须校验；数据基线注册、真实目录及实际参考 SQL 执行在第3、4组完成。
- 已有未提交改动保留，未提交 Git。openspec/ 仍受已有忽略规则影响。测试隔离 MySQL 在本轮收尾恢复停止。
