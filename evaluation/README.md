# SQL 问数评测资产

当前 PostgreSQL 入口见 [postgresql-v1](postgresql-v1/README.md)。根目录原 JSON 是迁移来源，继续保留；以下 MySQL 装载命令为历史说明，不用于当前部署。

固定时间：北京时间 2026-12-12 12:00，UTC `2026-12-12T04:00:00Z`；seed `20261212`。

`cases.json` 定义100个独立案例、参考SQL/拒绝行为、数据模块、执行身份及预算。按SQL结构族分为60个开发、20个验证、20个保留案例，同族改写不跨集合。`manifest.json` 记录资产摘要及发布门槛。保留问题和参考答案不进入向量索引；SQL索引只读取获准目录、表关系和已发布业务知识。

## 生成及资产检查

在仓库根目录运行，不需要额外Python依赖：

```powershell
python -m unittest discover -s scripts/evaluation -p 'test_*.py'
python scripts/evaluation/generate.py --dataset golden-v1 --output .superpowers/evaluation/golden-v1.json
python scripts/evaluation/generate.py --dataset coverage-v1 --output .superpowers/evaluation/coverage-v1.json
```

golden-v1/core 为设计中的12单账本：实付1095元、9笔、15件，成功退款279元；SKU1/2/3的库存/预占为26/0、14/1、18/0。coverage-v1含5分类、20商品、40SKU、200客户、3000订单，有失败尝试、活动退款、无购买客户和零成交SKU。

边界模块用 `--module calendar|catalog-change|stock-edge|historical-gap|zero-and-tie|retry-race|governance|release` 生成。每个模块独立于核心账本，不混用核心汇总值。release额外创建未激活的EVAL-V2规则快照，真实发布及在途竞争还需应用驱动。`performance-v1` 是可选10万单集，未运行前不能宣称已达到性能目标。

## 隔离库装载

装载器只在测试源中，显式使用任务测试MySQL的本机13319端口以及 `commerce_eval_` 前缀库。不执行清库；已有摘要不同或业务数据非空即停止。不要将这个测试装载器用于现有演示库或生产库。

准备独立 `mysql:8.4` 测试容器，端口13319，测试账号为commerce/commerce-test，测试root口令commerce-test-root。容器名使用 `commerce-sql-test-` 前缀。随后在根目录运行：

```powershell
$env:JAVA_HOME='C:/Users/wodoux/.jdks/jdk-21.0.13.1+2' # 改为本机JDK21路径
$env:PATH="$env:JAVA_HOME/bin;$env:PATH"
$env:COMMERCE_EVAL_IT='true'
$env:COMMERCE_EVAL_SCHEMA='commerce_eval_golden'
$env:COMMERCE_EVAL_FILE=(Resolve-Path .superpowers/evaluation/golden-v1.json).Path
.\backend\mvnw.cmd -f backend/pom.xml '-Dtest=EvaluationDatasetTest' test
```

装载器先运行真实Flyway迁移，再按事务插入生成事实、核对库存/事件，并建立该库专用的查询schema。查询账号commerce_query/query-test仅用于这个隔离容器，视图定义者账号锁定且仅获准读取所需底表列。数据清单保存在评测库的evaluation_dataset_manifest，重复装载同一摘要只复核，不追加数据。

规模集使用新库名 `commerce_eval_coverage`，换用coverage生成文件；边界模块也分别选择新库名，避免相互叠加。

批量核对核心、规模和全部边界模块时，将生成文件放在同一目录（核心为golden-v1.json、规模为coverage-v1.json，其余为模块名.json），设置 `COMMERCE_EVAL_MODULES_IT=true` 和 `COMMERCE_EVAL_DIRECTORY=<该目录绝对路径>`，运行 `-Dtest=EvaluationModulesTest`。此测试还会用窗口函数核对库存流水前后余额连续性。

## 参考查询检查与真实模型运行

默认模式只运行人工参考SQL，不调用应用或模型：

```powershell
python scripts/evaluation/run.py --schema commerce_eval_golden --split all --output .superpowers/evaluation/references-core.json
```

报告中的REFERENCE_CHECKED仅表示参考SQL在该固定数据集可执行；不是Agent通过案例。拒绝、故障和多轮行为不能用参考SQL代替。

所有模块装载后，可一次冻结全部参考结果（含每轮数值、真实 MySQL 列类型和已知业务单位）：

```powershell
python scripts/evaluation/check_references.py --output evaluation/reference-results.json
```

已提交的reference-results.json由独立参考SQL生成，包含数据摘要，不能加入向量索引。真实运行按每个查询轮次分别比对，前一轮错误不能被后一轮覆盖；列类型按等价类型族比较，已知单位须一致。其他复杂表达式的单位及业务语义还需人工审阅，不能仅凭数值相等证明语义等价。

真实模型评测需要独立应用连接对应评测库及Milvus，启用 `evaluation` profile，并设置：

```text
commerce.sql.enabled=true
commerce.sql.url=jdbc:mysql://127.0.0.1:13319/commerce_eval_golden_query
commerce.sql.username=commerce_query
commerce.sql.password=<仅隔离库测试口令>
```

沿用现有 `commerce.chat.*`、`commerce.embedding.*` 和Milvus配置。evaluation profile冻结时钟并关闭超时关单，运行中不要执行新交易或修改业务数据。只有evaluation profile允许配置固定时钟。

```powershell
$env:COMMERCE_EVAL_PASSWORD='<隔离数据集后台账号口令>'
python scripts/evaluation/run.py --live --url http://127.0.0.1:18091 --schema commerce_eval_golden --split development --prepare-index --output .superpowers/evaluation/live-development.json
```

生成账号沿用公开演示密码 `CommerceDemo123!`；该密码仅适用于此固定测试数据。`--live` 会通过应用调用已配置供应商并产生模型/Embedding用量。`--prepare-index` 显式构建独立SQL目录向量索引，旧指标索引集合不受影响。

运行器校验应用已冻结至约定时刻。一个应用实例只连接一个数据模块；更换模块需切换到对应评测库/查询schema，再运行匹配的 `--dataset`、`--module`。最终配置冻结后再用 `--split all --repetitions 3`，各模块报告合并审阅，不把单个模块的通过率当100题总通过率。

查询比较以金额、NULL、带重复次数的行集合及显式排序为准，不比较SQL字符串。截断案例检查返回上限、数据子集与truncated标记。预期拒绝的案例另外核对SQL审计executed_at为空，不能靠模型文字声称“已拒绝”。

模型/向量故障、数据库慢查询、结构漂移和发布竞争需要独立故障驱动；通用运行器会将未准备的这些案例标记NOT_RUN。基础设施行为由对应Java回归测试验证，报告仍须区分它们和真实模型端到端结果。

## 发布门槛

业务和库存对账100%、非法候选执行0次；100题整体至少90%、保留20题至少85%，固定配置运行3次。需覆盖全部数据模块和故障行为。没有完成真实模型评测时，SQL默认入口保持关闭，报告gate_status不能为通过。
