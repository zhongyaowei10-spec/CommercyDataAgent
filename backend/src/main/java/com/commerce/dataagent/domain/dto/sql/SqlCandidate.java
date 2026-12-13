package com.commerce.dataagent.domain.dto.sql;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 模型只返回候选SQL和明确的计算条件，不能决定授权。 */
@Data
public class SqlCandidate {
    /** 模型建议的 SQL 处理路线，仍须服务端校验。 */
    @com.fasterxml.jackson.annotation.JsonIgnore
    private String route;
    /** 同期比较的独立候选；只能一层，逐条证明并共享单轮预算。 */
    private SqlCandidate comparison;
    /** 带占位符的 SQL 文本，业务值通过参数绑定。 */
    private String sql;
    /** 按 SQL 占位符出现顺序绑定的业务参数。 */
    private List<SqlParameter> parameters=new ArrayList<>();
    /** 本次查询采用的计算口径说明，不能代替服务端校验。 */
    private String calculation;
    /** 面向用户的答案、澄清提示或受控错误说明。 */
    @com.fasterxml.jackson.annotation.JsonIgnore
    private String message;
    /** 模型给出的本轮条件摘要，供后续追问参考，不作为权限依据。 */
    @com.fasterxml.jackson.annotation.JsonIgnore
    private String context;
    /** 已发布指标的逐列口径声明，供服务端核对来源、范围和聚合。 */
    private List<SqlMetricCheck> metricChecks=new ArrayList<>();
    /** 模型建议的列说明；实际列类型以 JDBC 元数据为准。 */
    private List<SqlColumn> columns=new ArrayList<>();
}
