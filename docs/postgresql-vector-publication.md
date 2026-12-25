# pgvector 检索与知识发布

迁移第 4 组使用 MyBatis + pgvector 替换 Milvus。默认环境仅需应用和 PostgreSQL，普通启动不创建向量表。Embedding 模型沿用 Spring AI 接口，首版不使用 HNSW/IVFFlat，不沿用旧 Milvus 阈值或成绩。

## 空间与初始化

VectorSpace 以 SHA-256 稳定身份绑定 PGVECTOR-0.8.7、Embedding 模型及端点摘要、维度、COSINE、EXACT、排序/分数配置摘要、namespace 和 BUSINESS/SCHEMA 类型，不包含凭据。knowledge.vector_spaces 保存完整不可变记录；运行账号只能新增/读取，不能更新或删除该身份。

V007 新增 vectors_64 和 vectors_1536，维度为表结构的一部分；同维度模型仍按 space_id 隔离。64 维仅供 knowledge-index-test 的确定性模型，不作为真实语义质量证据。V008 收紧身份表权限，V009 将空间纳入业务/结构索引登记键，保留不同配置的历史索引。原 V001–V006 不改写，旧 collection_name 列前向改名为 space_id，旧索引登记标记失败，须重新构建，不能把原集合名当成新空间。

其他维度先由迁移身份准备。例如模型输出 1024 维：

```powershell
$env:COMMERCE_PG_URL='jdbc:postgresql://127.0.0.1:5433/commerce'
$env:COMMERCE_PG_MIGRATION_PASSWORD='<迁移密码>'
.\scripts\prepare-pgvector-space.ps1 -Database commerce -Dimensions 1024
.\scripts\prepare-pgvector-space.ps1 -Database commerce -Dimensions 1024 -Apply
```

命令使用本机 PostgreSQL psql；没有本机客户端时可增加 `-Container <本项目PG容器名>`，使用容器内 psql。容器模式还校验本项目标签、localhost 及显式端口映射，拒绝不匹配目标。默认只展示目标，校验数据库与 JDBC URL 一致，拒绝 1–16000 外的维度。Apply 仅创建指定维度表，不改变旧表、不清库、不注入应用迁移权限。对应 SQL 在 scripts/postgresql/prepare-vector-dimension.sql。更改模型/端点或维度须准备新空间并重建，不混写旧空间。

## 存储、查询与证据

- PgVectorTypeHandler 以 PG vector 类型绑定 float[]，校验维度、有限值及非零范数；数据库还检查列维度和零向量。
- 稳定主键为 space_id/namespace/kind/release_version/entry_id，重试 upsert 不重复条目。正文按字段长度前缀计算摘要，候选总摘要按稳定 entryId 排序生成。
- Provider 表名仅由校验后的整数维度产生；模型、版本、类型、namespace、正文和向量均绑定，不接受用户标识符或运行期 DDL。
- 查询先限定空间、namespace、业务/结构类型、发布版本及可选知识类型，再按精确余弦距离、entryId 的 C 排序取 K。K 为 1–200，保留实际返回数量；数据库异常向上传递，不伪装无命中。
- 原始 distance 为余弦距离，范围 0–2；score = 1 − distance，范围 −1–1，不默认截断负分。无默认质量阈值，后续阈值必须以 PG 真实样本重新校准。
- 线上 namespace 为 online；评测工厂使用服务端校验的 eval_... namespace，业务和结构分别存于独立空间。同 ID 跨版本、模型、类型和评测范围均不串读，普通查询不能召回评测标准。
- SQL 任务固定 businessSpaceId/schemaSpaceId，初始召回、Tool 和修复阶段核对冻结身份。结构 Tool 读取本轮授权目录，不执行任意向量或数据库命令。新证据来源为 PGVECTOR/SQL_SCHEMA_PGVECTOR；评测原始命中另保留 distance/spaceId。

## 构建、恢复与激活

1. 管理员提交草稿时锁定修订，冻结启用条目、规则、模型/维度/空间及内容摘要，创建 QUEUED。相同修订返回同一候选。
2. Worker 沿用现有条件领取、令牌和租约，进入 BUILDING。Embedding 每批最多 20 条，在数据库事务外调用，随后经 Mapper 幂等写入。普通问数不触发隐式构建。
3. 全部写入后核对数量及逐条摘要，完成后 INDEXED；失败为 FAILED，安全错误不含供应商响应。管理员显式重试复用版本和条目 ID，过期租约可恢复，旧令牌不能提交完成状态。
4. 激活前核对全量向量、代表性召回、SQL 目录、代表问法和候选/当前规则对账。缺向量、摘要错误、配置不符或检索失败均保留旧生效版。
5. 最后短事务锁定唯一生效指针，确认它仍是校验时的版本，复核候选状态、计数、空间/摘要和目录身份，再整体切换并记录操作者与时间。事务内不调用 Embedding/生成模型；并发发布不能覆盖校验之后已变化的指针。
6. 已开始轮次使用旧版与旧空间，新轮次取当前生效版。旧向量不自动删除；模型变化不保证旧空间可在新配置下继续检索，须保留/恢复匹配配置。首次没有有效索引时明确未就绪。

管理员页面显示空间、维度、状态、失败原因及检索距离/分数。可以在构建候选后检索或试问，INDEXED 不等于已经生效。

## 健康与配置

/api/health 改为 postgresql、pgvector、knowledge、embedding、worker 五个独立状态，不再探测 Milvus HTTP。数据库/扩展不可用与无已发布知识、未构建索引、维度未准备、Embedding 未配置分开。知识或模型尚未就绪不阻止商城使用。

COMMERCE_EVAL_WORKER_ENABLED 默认 false，关闭显示 DISABLED；启用显示 CONFIGURED，只表示配置启用，实际连接和评分由评测任务确认，不伪装远程健康。Worker 不获得 PG 凭据。Agent 只读通道仍由 COMMERCE_SQL_ENABLED 单独控制，见 [查询协议](postgresql-agent-sql.md)。

## 范围与回退

本组验证真实 PG/pgvector、MyBatis、Graph、发布及 UI；生成/Embedding 模型使用显式测试替身，不代表真实语义质量或 Ragas 成绩。第5组已完成 [评测数据库、冻结基线、任务和报告适配](agent-evaluation-runtime.md)，默认部署全链路及真实模型验收留在第6、7组。

迁移为用户授权重建切换，不提供 MySQL/Milvus 双写兼容。失败候选不改生效指针，重试只作用于同一候选；已迁移数据库若要回退，必须恢复匹配应用与数据库版本。旧 MySQL/Milvus 环境和卷保持不动。详见 [本组验收](superpowers/reports/2026-12-20-postgresql-group-4-acceptance.md)。
