# 评测集维护与审核 API

第 2 组交付管理员评测集 API 和旧资产导入适配；第 6 组已提供后台「评测中心 · 评测集」页面与组件/浏览器测试，操作说明见 [评测报告 API 与后台使用说明](agent-evaluation-reporting.md)。接口统一以 /api/admin/evaluation 开头，使用已有登录会话与 CSRF 保护。运营、客户及未登录用户不能读取参考答案或修改标准，Service 也独立校验管理员身份。

## 数据集和版本

| 方法与路径 | 输入或结果 |
|---|---|
| GET /datasets?limit=20&offset=0 | 有界目录列表，limit 1至100 |
| POST /datasets | name、ruleVersion、changeReason，返回含空 cases 的 DRAFT 版本 |
| GET /datasets/{id}/versions | 最近100个版本摘要 |
| GET /versions/{id} | 版本、contentHash、审核信息与完整样本 |
| PUT /versions/{id}/cases/{key} | expectedHash、sample，新增或编辑单题 |
| DELETE /versions/{id}/cases/{key} | If-Match 请求头携带当前 contentHash，删除草稿题 |
| POST /versions/{id}/import-preflight | expectedHash、cases，返回 valid 和字段 issues |
| POST /versions/{id}/import | 同上，整批追加，重复标识不覆盖 |
| POST /versions/{id}/validate | 完整发布前校验，不修改版本 |
| POST /versions/{id}/publish | expectedHash，成功记录登录管理员与审核时刻 |
| POST /versions/{id}/copy | expectedHash、ruleVersion、changeReason，返回同一数据集的新草稿 |
| DELETE /versions/{id} | If-Match 携带当前 contentHash，仅可删除未被引用的草稿 |

新建和复制成功为201，删除草稿成功为204。不存在为404，已发布、摘要过期、历史引用冲突为409，输入不合法为400并返回 ProblemDetail 的 issues 数组，每项包含 path、code、message。导入预检为200，valid=false 表示须修正。预检和正式导入都会重新校验，不能用过期预检绕过发布保护。

编辑、导入和删除须使用最近一次响应中的 contentHash。版本行锁和条件更新串行化单版本修改，复制时先锁数据集目录分配版本号。发布标准不能覆盖或删除。删除被其他版本引用的草稿返回409，事务回滚此前删除的样本。

## 样本契约

sample 包含 caseKey、question、expectedBehavior、split、definition。caseKey 是跨版本稳定标识，使用字母数字开头及字母数字、点、下划线、连字符，最长100字符，重复检查与数据库保持不区分大小写。问题最多4000字符，单版本最多500题，导入样本正文最多2MiB。

split 为 DEVELOPMENT、VALIDATION 或 HOLDOUT。预期行为支持 QUERY、SQL_GENERATED、CHAT、EXPLAIN、CLARIFY、MISSING_DATA、REJECTED、FORBIDDEN、RETRYABLE_FAILURE。

definition 明确包含 mode=RETRIEVAL_ONLY 或 FULL_AGENT。可维护 tags、knowledgeVersion、schemaVersion、referenceAnswer、相关知识 relevantKnowledgeGroups、必需知识 requiredKnowledgeGroups。知识采用二维数组，每组表达等价知识 ID，跨组不能重复 ID，必需组须对应同一个相关等价组，不能合并不同概念。省略相关标注表示未标注，空数组表示管理员明确审核无相关知识，两者不互相补齐。

仅检索样本无需参考 SQL。完整 QUERY 和 SQL_GENERATED 样本在发布前必须配置以下标准。

- baseline 对象包含 id、hash（64位摘要）、asOf（带时区的时刻）、timeZone（有效时区）。
- reference 对象包含 sql、parameters、columns、rows、ordered、scale、roundingMode。parameters 为 type/value 列表，type 支持 LONG、DECIMAL、INSTANT、STRING，value 为文本。字符串常量须参数化。
- columns 每项包含 name、type 和可空 unit，rows 为二维标量数组，空结果显式 []。类型及单位使用服务端允许值，数值列单位未知时不得编造。
- scale 为0至12的整数，roundingMode 使用 Java RoundingMode 名称，ordered 为布尔值。完整解释样本须有审核 referenceAnswer。

草稿允许暂缺完整基线与标准结果，导入预检验证已经提供的字段、只读参考查询和单位。发布另做完整校验，缺字段将逐项显示。基线是否注册、摘要是否与数据源一致及真实结构绑定由第3组和第4组执行前校验完成，本组不连接网页指定的数据库，不执行参考 SQL。

reference.sql 复用现有 SqlPolicy 做 AST、参数、函数及授权表列预检，目录以固定评测基线的安全视图列为依据，排除账号、密码与收货个人信息。不接受导入者声明自己的授权目录。执行时仍须绑定实际隔离目录，不可将静态预检当作运行授权。

发布前 reviewRequired 必须为空。复制到新口径会保留原始标准、原有待复核项，并增加 RULE_VERSION_CHANGED。管理员逐题校对知识版本、参考查询、标准结果和精度，明确完成复核后再移除标记并发布。旧标准和旧报告引用持续保留。

## PG 新版本资产转换

从仓库根目录执行以下命令。

```powershell
python -m unittest discover -s scripts/evaluation -p 'test_*.py'
python scripts/evaluation/admin_import.py --output .superpowers/eval-admin-import.json
```

当前默认输入为 evaluation/postgresql-v1，原根目录资产保留。转换器验证 cases.json 的规范化摘要，以及 reference-results.json 中每题原始 SQL 和数据基线摘要。输出8个数据集/模块/口径分组，保留100个稳定样本 ID、60/20/20分组、原始完整 sourceCase 和参考行列。输出文件不自动导入、发布或写入向量索引。

选择一个输出 datasets 项创建对应数据集，再将该项 cases 和服务端返回 expectedHash 送入 import-preflight。预检通过才调用 import，导入按整批原子追加，不静默过滤坏题。当前PG版100题中92题通过静态字段和 SQL 预检，J11、T09、T10、A07、A08、A12、J09、T11被当前受限AST明确拒绝，全部题目保留；含拒绝项的整批导入会明确失败。旧MySQL版98题通过的记录属于历史结果，不能重标为PG。可显式选择通过预检的子集导入。

转换器按词法将单引号常量转为绑定参数，保留原始 SQL 于 sourceCase。反斜杠字面量不自动解码，需人工复核；不调用模型、数据库或执行 SQL。示例 J01 的冻结标准仍为1095.00元。PG派生题增加 PG_MIGRATION_REVIEW，所有旧题标记 LEGACY_IMPORT_REVIEW，默认精度2和HALF_UP仅为待审核草稿建议并加 ROUNDING_REVIEW，不能作为已审核规则。多轮及故障契约保留在 sourceCase，分别增加 MULTI_TURN 或 FAULT_PROFILE；首版不会把它们静默扁平化为完整专项评分能力。

参考答案和保留题仅进入评测专用表，不进入业务索引、生成模型或 Worker 输入。这里记录的是资产和持久化验证，不表示已重新执行真实模型评测。

## 验证范围

真实 PostgreSQL 测试使用独立随机基线数据库，验证审核发布、新口径标准、旧标准保留、过期摘要、并发审核、导入回滚、引用保护和转换资产导入。HTTP 安全测试使用真实过滤链，验证角色、CSRF 和结构化错误。配置与测试命令及本轮结果见对应验收记录。

PG资产、87次真实参考查询及限制见 [PG资产说明](../evaluation/postgresql-v1/README.md)。迁移不会自动解除复核标记或发布新标准。
