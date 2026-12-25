# PostgreSQL迁移第6组验收

日期：2026-12-20。范围migrate-to-postgresql-pgvector 6.1–6.2，直接在main、当前主智能体顺序执行，复用tasks.md，未创建子智能体/worktree/计划，未提交或归档。第7组真实质量与最终跨模块验收保持未完成。

## 交付

- `scripts/postgres-environment.ps1`：默认演练，明确项目/数据库/卷；独立Initialize、逐库Backup、空库Restore及精确Reset。核对Compose配置、容器项目/服务/工作目录、PG挂载/健康与卷标签；非空恢复、错误卷/项目、被外部容器引用的卷拒绝。Reset -Apply还需完整ExpectedVolume，只删除明确app/postgres及该PG卷，打印整卷实际数据库范围。
- `scripts/prepare-evaluation-database.ps1`：显式创建新commerce_eval_数据库，复用全局非特权角色，在事务中引导schema/扩展/权限；已存在拒绝覆盖。创建数据库与事务引导分开，后者失败保留目标待核查，不误报就绪。
- `scripts/remove-legacy-volume.ps1`：旧卷独立步骤，仅匹配明确项目的mysql-data/milvus-data/etcd-data及归属标签，被任何容器引用即拒绝。没有清理实际旧环境。
- 默认Compose仍仅app+postgres，可选Worker。新增compose.smoke.yaml显式启用确定性profile，生成身份test-agent-v1、64维test-hash-v1，并清空远程模型凭据，避免本机.env标签污染测试证据。
- 四份原smoke脚本改PG、RETURNING/UPDATE FROM/DELETE USING、UTC和完整商品快照；交易夹具按真实外键逆序清理。知识失败用向量写权限撤销/恢复，保持PG及旧版读取，不再停启Milvus。
- agent-evaluation-smoke覆盖发布、SQL_ONLY零执行、RESULT_ONLY隐藏SQL/参数、独立基线准备登记、标准审核发布、两种任务模式及报告。浏览器夹具统一受控PG查询入口；当前真实页面组合为playwright.pg-smoke.config.cjs。
- README、需求、技术栈、MVP、部署/恢复、评测运行与Worker说明同步；旧归档及原100题标准保持原样。

## 环境与真实结果

专用Compose项目commerce-pg-group6-test，app 127.0.0.1:18096、PG 127.0.0.1:15449，卷commerce-pg-group6-test_postgres-data。镜像沿用已固定PG18.7/pgvector0.8.7 digest；主库commerce，基线commerce_eval_smoke，损坏归档测试库commerce_eval_corrupt。只操作本次项目。

| 验证 | 结果与边界 |
|---|---|
| 空库启动/初始化 | PG受控引导健康，Flyway9个版本完成；应用运行账号无DDL。再次Initialize无待执行迁移，不覆盖规则/数据 |
| compose-smoke | 实际打包应用+PG，静态资源、5账号/2分类/默认SKU、三角色/归属/CSRF通过 |
| trade-smoke | SHOP-01至08通过，包括下单318、最后一件库存竞争、支付及退款幂等、独立退款日、交易失败回滚和清理 |
| analytics-smoke | MET-01至07通过，318/258/60、区间排他上界、退款日期、零基期、历史商品快照、规则重算及固定版本明细保持 |
| knowledge-smoke | 四类知识/权限/过期修订、规则试算、pgvector实际数量、幂等构建、旧快照/停用、受控写失败与恢复通过 |
| 统一Agent HTTP | 显式构建并激活知识；SQL_ONLY有SQL/未执行标记，审计executed_at计数0；RESULT_ONLY有实际结果、响应无SQL/参数 |
| 评测HTTP | 新建并审核发布独立PG-SMOKE-DAY工程标准；RETRIEVAL_ONLY、FULL_AGENT均COMPLETED，固定2026-12-09实付537.00与独立参考一致，报告engine/db及显式test-agent-v1身份正确 |
| 浏览器 | 最终5/5通过，打包应用+真实PG：看板筛选/排行/明细/空集、筛选失败可重试、知识维护/候选状态、运营入口隔离、商城购物车。筛选失败分支显式HTTP故障注入，其余业务不由API模拟替代 |
| 备份/重置/恢复 | app停止后逐库保存main.dump和baseline.dump；拒绝非空覆盖；精确Reset后PG空卷引导，两个库Restore成功。主库账号/订单/轮次/向量/任务数量恢复前后均5/7/12/243/6；历史537.00报告不变，基线重新登记核验角色权限、封存事实和原指纹通过 |
| 恢复失败 | 构造本次空库commerce_eval_corrupt，非法归档pg_restore明确失败；单事务、出错即停，不启动该库后续运行。app运行中尝试Restore也明确拒绝 |
| 无模型/Worker关闭 | demo普通profile清空模型配置：PG=UP、embedding=NOT_CONFIGURED、worker=DISABLED，向量/知识未就绪明确展示；管理员登录和经营看板仍可用，无需Worker或外部模型 |
| 旧卷工具 | 仅创建并移除本次空模拟旧卷commerce-pg-group6-legacy-test_mysql-data，演练无删除、显式Apply精确删除；没有使用实际旧数据卷 |
| 核心目标守卫TDD | 新脚本缺失时dry-run回归失败，最小实现后2/2通过；错误项目、错误ExpectedVolume及缺失恢复文件在变更前拒绝 |
| 后端全量 | JDK21 `.\backend\mvnw.cmd -f backend/pom.xml test`：365项，245通过、120环境跳过、0失败/错误。未启用硬编码15439专用集成开关；本组实际PG通过上述15449 HTTP/部署路径验证，不将跳过算通过。第5组370项/369通过/1跳过的真实集成证据保留，不冒充本次重跑 |
| 评测Python脚本 | 15/15通过；默认容器/端口改为正常PG入口。Worker协议/代码未变，复用第5组33项证据 |

前端业务源码与依赖未改，复用第5组39项单元测试/两端build证据；本组Maven package及Docker app构建成功，部署使用同源静态资源，新增/修改浏览器夹具由实际5项回归和语法检查验证。

## 标准、失败记录与未验证事项

初次工程评测复用旧J01自然问法时，确定性TestChatAgentModel返回CLARIFY，参考查询1095.00成功，业务正确率0。原因是替身不支持该自然时间表达，不能改原题、预期或生产策略掩盖。本组保留原100题和这个失败记录说明，另建独立PG-SMOKE-DAY明确日期工程样本，标准537.00由同一固定账本的独立参考SQL核对。它验证部署和对账链路，不算原100题通过率。

工程任务COMPLETED但quality=INCOMPLETE：没有完整检索标注及真实评判质量，Faithfulness按适用性为N/A，不生成伪Ragas分数。旧METRIC模式agent/release浏览器专项保留场景、PG夹具/故障入口已转换，本组未计作当前统一Agent页面通过数；当前发布、历史/输出边界由HTTP及前5组集成证据覆盖。真实模型问法、RAG/经营准确率、Ragas、时延与最终全量集成仍属第7组。

## 自查、兼容与回退

按java-code-review由当前主智能体自查（不是子智能体Review）。本组未修改Java生产行为/版本或业务契约，审查部署/配置对运行身份、模型profile、初始化和测试路径的影响；L4追加精确项目/卷/挂载、跨库备份完整性、权限恢复、恢复拒绝与失败事务、种子幂等及故障权限finally恢复检查。

自查修复：卷引用核对使用完整容器ID；备份明确逐库，恢复前检查空目标；单独准备评测库避免重复全局CREATE ROLE；测试profile固定生成模型身份并清空远程凭据；旧夹具补齐product_id/product_code和不可级联流水清理。金额/日期/分母和原标准未放宽。当前范围无未解决阻断问题。

恢复前停止app/外部写入，使用匹配PG/扩展/角色和应用版本；保持原owner/ACL，不导出集群密码。Reset是整卷删除，基线必须分别备份或按原固定资产重建后核验；不自动DROP、clean、repair或改写历史。实际旧环境保留，不提供自动MySQL反向迁移。

本机日志位于.superpowers/pg-group6-*.log，归档/配置仅为本次隔离测试资源，未提交凭据。清理只针对精确本次项目，结果在收尾记录。

收尾自查补充：数据库名超过PG的63字符标识符上限时先拒绝，避免CREATE DATABASE静默截断；先补dry-run回归失败，再修复两个运维入口，相关2项守卫测试通过，不重跑无关Java/浏览器。

最终检查：OpenSpec strict通过，git diff --check通过（仅既有LF/CRLF提示），新文件空白检查通过，旧三份JSON与HEAD哈希一致。tasks.md为20/22，只余第7组2项。已精确Reset移除本次app/postgres与PG卷（含三个本次数据库），核对空网络标签后移除本次network；本次空模拟旧卷已移除，未操作实际旧卷或其他项目。Docker镜像作为构建缓存保留，本机备份与日志保留供复核。
