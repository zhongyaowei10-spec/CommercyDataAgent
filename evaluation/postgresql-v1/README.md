# PostgreSQL 评测资产 v1（待审核）

从根目录原有 cases.json、reference-results.json 派生新的 POSTGRESQL/PG-S1 资产，原文件及历史成绩保持原样。100 个 case ID、知识组、参考值和开发/验证/保留分组60/20/20不变，seedVersion=golden-pg-v1；manifest 保留来源和新摘要。所有导入样本带 PG_MIGRATION_REVIEW，状态为 DRAFT_REQUIRES_REVIEW，不自动发布。

参考 SQL 改为授权 q_* 视图、PG 时间/区间/布尔聚合，列类型转换为 PG 类型并保留来源类型。8份基线、10个独立夹具模块（含 zero-and-tie/release）分别初始化，不能混用金额。golden-v1/core 标准：实付1095.00、成功退款279.00、支付订单9；318.00 为另一个隔离场景。

## 生成、初始化与导入

```powershell
python scripts/evaluation/postgres_assets.py
python -m unittest discover -s scripts/evaluation -p 'test_*.py'
python scripts/evaluation/admin_import.py --output .superpowers/evaluation/pg-import.json
$env:COMMERCE_PG_URL='jdbc:postgresql://127.0.0.1:15439/commerce_eval_golden'
.\scripts\prepare-evaluation-baseline.ps1 -Database commerce_eval_golden -Container commerce-pg-eval-it -Dataset golden-v1 -Module core
# 核对目标后加 -Apply，需要独立迁移凭据；数据库/schema及结构必须已按部署文档准备
```

准备脚本只向空白 evaluation_facts 装载，原子完成事实/清单/视图及权限封存，不清库。已有表或清单导致失败回滚，不能反复覆盖。需要重建时使用新的明确命名基线。详细配置、登记及索引流程见 [运行说明](../../docs/agent-evaluation-runtime.md)。

后台导入使用 admin-import.json 各 dataset 的 cases，先预检再人工审核。真实测试覆盖全部100题：92题通过当前导入语法预检；8题 J11、T09、T10、A07、A08、A12、J09、T11 被受限 AST 明确拒绝，涉及当前未支持的相关派生表、EXTRACT、窗口或区间语法。题目全部保留，不自动删除、不靠修改预期或放宽权限通过。92题也仍需完成原有复核标记后才能发布。

## 核对与限制

真实 PG 测试已执行全部87次参考查询，与原冻结行、顺序、重复、NULL、金额和类型核对通过。原生 PG 能执行参考 SQL 不等于全部语法可进入 Agent 的受限校验器。完整 Graph/检索工程测试使用确定性模型，真实模型/Ragas质量属于后续验收。

本地核心模块核对示例（需 COMMERCE_REFERENCE_PASSWORD；审计读取另需 COMMERCE_DB_PASSWORD）：

```powershell
python scripts/evaluation/run.py --container commerce-pg-eval-it --database commerce_eval_golden --dataset golden-v1 --module core --split all --output .superpowers/evaluation/pg-core-reference.json
```

该核心选择85题，65题运行参考查询，20题需应用/故障驱动，记 NOT_RUN；gate_status=NOT_EVALUATED，不将此结果冒充 Agent 正确率。全量参考契约由 PgEvaluationAssetTest 对8份独立基线验证。check_references.py 仅用于审核后显式输出新结果，禁止用其输出覆盖旧标准来消除差异。performance-v1 未做本组压测。

资产校验中的generate_assets()默认只返回内存契约，避免单测重写已存在文件；显式运行postgres_assets.py才生成派生文件。真实质量终验与独立SQL/确定性模型分开，12月21日Embedding已修复且实测完成，质量仍INCOMPLETE，详见[真实实测记录](../../docs/superpowers/reports/2026-12-21-postgresql-7.1-real-acceptance.md)。

real-migration-review.json为带审核元数据的实测包；后台导入取其cases数组，不能将整个对象当样本数组。本包7条原开发题的文字/预期未改，新增分支单独标识，不使用保留集，也不替换原100题标准。
