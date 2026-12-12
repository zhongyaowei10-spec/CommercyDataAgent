# 交易、库存与 SQL 问数实施记录

日期：2026-12-12，Asia/Shanghai。执行与 Review 均由当前主智能体完成，属于作者自查，没有使用子智能体或独立审阅者。

实施提交原位于 `codex/commerce-business-sql`，后按用户要求将全部 10 个实施提交快进整合到主目录的 `main`。项目唯一 Git 工作目录为 `D:/git project/CommerceDataAgent`；后续开发、验证和提交均使用此目录，不再创建额外 worktree。原工作目录中已有的 `compose.yaml` 修改保持原字节不变。本次只迁移任务专用 MySQL，不升级原演示库、不切换原运行应用。

## 已落地的行为

| 范围 | 实现 |
| --- | --- |
| 商品经营 | 分类、商品主档及 SKU 新增、修改和停用；分类变更同步兼容列；停用目录不能结算；已有商品仍可维护下架状态 |
| 库存 | SKU 行锁、有序版本、每 SKU 唯一期初、类型与增减约束；当前余额和流水同事务；手工调整保留原因、备注和幂等键 |
| 下单与关单 | 成交商品、规格、分类和价格快照；下单预占；30 分钟支付期限；用户关闭或超时关闭只释放一次；状态历史同步提交 |
| 支付退款 | 独立尝试记录；失败先提交再返回错误；同键重放不重复调用模拟资金网关；成功事件及库存只变更一次；失败退款仍占用活动申请并阻止发货 |
| 履约 | 整单发货及收货；订单与发货记录的收货时间一致；继续保持未发货整单退款的范围 |
| SQL 查询面 | S1 目录、13 个明确列投影视图、表列及关系知识、规则绑定和历史覆盖声明；独立查询 schema 与只读账号；不暴露密码、收货地址和自由备注 |
| SQL 执行 | 全语句 AST 与嵌套作用域校验，未知节点拒绝；参数化；5 秒 SQL、4 并发、1000 行、1 MiB；查询超时及整轮预算；配置或权限错误不回落到写账号 |
| Agent | 沿用七节点 Graph、会话归属和历史快照；METRIC 为原默认模式；SQL 固定本轮规则、目录及 as_of，保存 SQL 结果、口径与审计；显式失败重试追加一次 |
| 向量索引 | 独立 SQL 目录集合；身份按规则、目录、模型及维度登记；管理员显式准备；重开适配器后复用持久索引 |
| 评测资产 | 固定 12 单账本、3000 单规模集、8 个边界模块；100 案例按全部轮次的结构连通族划分 60/20/20；参考答案及保留题目不进入向量索引 |
| 最小界面 | 后台商品与库存入口；可选 SQL 模式及结果表；展示 NULL、单位、口径、时间、截断和版本；延续已有会话隔离与界面现场 |

Flyway 新增 `V010` 至 `V013`，没有重写旧迁移。14 份新增持久表的表注释和全部字段注释均已通过真实 MySQL 核对，未发现空注释或缺少中文的注释；既有业务表的新增字段也使用简短中文 COMMENT。V013 用于补充期初唯一及库存增减约束，并检查既有支付成功明细金额。

## 数据与参考结果

冻结时间为北京时间 `2026-12-12 12:00`，seed 为 `20261212`。固定业务时钟仅允许 evaluation profile 使用；执行耗时和预算使用单调时钟，避免冻结业务日期造成超时失效。

- 核心账本：12 单，成功支付 1095 元、9 单、15 件，成功退款 279 元；SKU1/2/3 库存与预占分别为 26/0、14/1、18/0。
- 规模集：5 分类、20 商品、40 SKU、200 客户、3000 订单、5972 明细、11953 库存流水；覆盖失败尝试、活动退款、无购买客户和零成交 SKU。
- 核心、规模和全部 8 个边界模块均装载至各自 `commerce_eval_*` 库，通过库存增量、前后余额连续性、订单明细及成功事件金额对账。
- [reference-results.json](../evaluation/reference-results.json) 保存 100 案例的参考检查记录，78 个案例、87 个查询轮次完成真实 MySQL 参考计算，22 个行为案例为 NOT_RUN；`gate_status=NOT_EVALUATED`。

参考结果含每轮数值、列类型及已知单位。运行器逐轮比较 Decimal、NULL、重复行、显式顺序、截断、类型及已知单位，并检查拒绝/澄清/缺数据轮次没有成功执行记录。参考计算不调用 Agent，不能作为真实模型正确率。

## 验证结果

JDK 21 下运行 `./backend/mvnw.cmd -f backend/pom.xml test`，并启用全部隔离集成及数据模块环境开关：**133 tests，0 failures，0 errors，0 skipped，BUILD SUCCESS**。完成时间为北京时间 2026-12-12 18:23:42。

其他已验证项：

| 命令或检查 | 结果 |
| --- | --- |
| `pnpm --dir frontend test` | 5 suites、33 tests 通过 |
| `pnpm --dir frontend build` | 商城与后台两端构建通过 |
| `pnpm --dir frontend exec playwright test --config playwright.business.config.cjs` | Chrome 3 用例通过，拦截 API |
| `pnpm --dir frontend exec playwright test --config playwright.workspace.config.cjs` | Chrome 10 个既有工作区回归通过，拦截 API |
| `python -m unittest discover -s scripts/evaluation -p 'test_*.py'` | 8 tests 通过 |
| `python scripts/evaluation/check_references.py --output evaluation/reference-results.json` | 78 案例 / 87 查询轮次完成参考检查，22 行为案例未执行 |
| MySQL 注释检查 | 14 张新表的表/列注释完整且包含中文 |

后端集成测试使用真实 MySQL 8.4 和 Milvus 2.6.23；问答模型及 Embedding 是显式测试替身。覆盖最终一件并发预占、失败支付独立提交、重复支付退款、超时关单、目录停用、物理列类型漂移、写权限账号误配、SQL AST 拒绝、结果上限、查询超时、SQL 重试归属、在途版本固定、历史不重算和索引重开。250 ms 总预算测试还检查 MySQL processlist 中已不存在该查询，验证服务端停止执行。

复跑时先按 [评测说明](../evaluation/README.md) 生成和装载测试数据、按 [授权模板](../scripts/provision-query.sql) 准备隔离查询账号。后端环境如下，所有口令均为任务隔离库的测试值：

```powershell
$env:JAVA_HOME='C:/Users/wodoux/.jdks/jdk-21.0.13.1+2' # 替换为本机 JDK21
$env:PATH="$env:JAVA_HOME/bin;$env:PATH"
$env:COMMERCE_BUSINESS_IT='true'
$env:COMMERCE_AGENT_IT='true'
$env:COMMERCE_TEST_MYSQL_PORT='13319'
$env:COMMERCE_TEST_MYSQL_PASSWORD='commerce-test'
$env:COMMERCE_TEST_MILVUS_PORT='19549'
$env:COMMERCE_EVAL_IT='true'
$env:COMMERCE_EVAL_MODULES_IT='true'
$env:COMMERCE_EVAL_SCHEMA='commerce_eval_golden'
$env:COMMERCE_EVAL_DIRECTORY=(Resolve-Path .superpowers/evaluation).Path
$env:COMMERCE_EVAL_FILE=Join-Path $env:COMMERCE_EVAL_DIRECTORY 'golden-v1.json'
.\backend\mvnw.cmd -f backend/pom.xml test
```

本次测试容器为 `commerce-sql-test-mysql`（13319）和 `commerce-sql-test-milvus`（19549，健康端口19099），与 `commerce-demo-*` 分开。测试容器保留供复跑；不清理演示数据。

## 自查修正

修正均有回归验证：

1. 补齐数据库期初唯一及流水类型约束；MySQL CHECK 的错误码为3819，测试按数据库错误码核对。
2. 使用单调时钟计算耗时和预算，SQL 目录召回受 6 秒和最多4工作线程限制。
3. 每次执行前核对只读账号实际授权，拒绝写权限、未核验角色和转授权。
4. 同版发布指标与业务别名按最长术语识别，避免把“实付订单数”误判为金额；无法证明口径的候选拒绝执行；已发布指标使用确定单位。
5. 购买历史不完整时返回 MISSING_DATA；“不是利润”等明确排除措辞不误触发利润缺数据分支；净收款与客单价补入目录种子。
6. 删除不再使用的旧库存直接写 Mapper，避免后续绕过流水事务；停用分类仍允许已有商品维护，但不允许新增 SKU。
7. 评测从仅比较末轮改为逐轮比较，全部轮次参与结构族划分，防止跨集合泄漏；增加类型/单位契约及实际召回、SQL、范围和版本证据。

## 剩余验收与能力边界

- 尚未调用真实问答模型或远程 Embedding 完成 100 题、3 次端到端验收，没有整体/保留集正确率、真实语义召回或真实模型 P95 结论。SQL 继续默认关闭，不能据此宣称达到上线门槛。
- SQL AST 支持经过约束的 CTE、派生表、UNION ALL、子查询、CASE 和窗口结构；关联必须能追溯到目录关系。已发布指标的自动口径证明目前覆盖直接事件/订单/成交明细聚合及 TOTAL/CATEGORY/SKU/DAY。复杂 CTE 指标、条件聚合比较、贡献和派生比例可能被要求澄清；需要结合真实模型评测扩展证明器。不能用放宽白名单或把任意声明当作证明来通过案例。
- 未知历史保持 NULL/覆盖声明。新老客已有服务端完整性校验；历史库存的期初前缺数据、多轮条件继承及复杂非发布指标仍需真实模型和变体验证，不能仅以参考数值碰巧相等认定语义正确。
- G14/G18/G19/M15 等故障/发布竞争仍需完整真实模型故障驱动。Java 测试验证基础设施行为和同轮版本固定，不能代替对应端到端案例。
- 浏览器回归拦截 API，实际业务写入由 Java + MySQL 集成验证；未进行真实浏览器、真实模型和全部业务 API 联合压测。可选10万单性能集未装载、未验收。
- 商品列表当前有200条上限，流水按游标有界查询；更大经营规模的目录分页另行扩展。

## 实施判断及代价

以下判断按执行记录的先后顺序列出：

1. 用户“开始实施”授权本地实施，无需再次询问批准；原运行库不迁移。若理解错误，代价为回退本地分支，原演示库无变更。
2. Git Bash 辅助脚本路径不可用，使用 PowerShell/Python 维护同一执行记录；遵守不使用子智能体的偏好。代价是仅有作者自查，没有独立 Review 保障。
3. MyBatis 投影使用显式别名，不打开全局驼峰映射，避免改变旧 Mapper。若映射遗漏，影响相应新投影，需补充映射回归。
4. 选择固定 JSqlParser 5.3，解析完整语句列表；递归和未支持 AST 默认拒绝。代价是可用 SQL 是受控子集，部分等价写法需要扩展校验后才可使用。
5. 表/关系知识使用独立 SQL 索引，原四类知识编辑器继续兼容。代价是部署额外维护一个集合和版本登记，索引未准备时 SQL 不可用。

用户后续明确要求整合至主目录，故已在本地快进整合到 `main`；不推送、不创建外部发布。没有另列仅风格或排版性质的待办优化。

## 仓库归并

2026-12-12 按用户要求移除三个额外 worktree。两个旧 worktree 分别留有182、69项已修改或未跟踪记录，没有将这些旧版本覆盖到当前实现。全部三个工作目录先完整保存为普通文件备份（排除 Git 链接文件），并逐文件校验已修改/未跟踪文件的 SHA256；旧目录的 HEAD、状态以及暂存/未暂存补丁一并保存。

备份目录：`C:/Users/wodoux/.codex/worktree-backups/CommerceDataAgent/2026-12-12-consolidation`。各备份仅为普通文件，不是额外 Git 仓库。主目录中原有的 Git stash 不删除；为移除旧 worktree 而保存的恢复记录也不删除。
