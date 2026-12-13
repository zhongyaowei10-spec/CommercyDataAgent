package com.commerce.dataagent.domain.vo.agent;

import lombok.Getter;
import lombok.Setter;

/** 单轮问数结果快照，回看时不随当前规则或后续对话变化。 */
@Getter
@Setter
public class AgentTurnVO {
    /** 本轮固定的 SQL 元数据目录版本，区别于知识规则版本。 */
    private String schemaVersion;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private String comparisonSql;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private java.util.List<Object> comparisonParameters;
    private com.commerce.dataagent.domain.dto.sql.SqlResult comparisonResult;
    /** SQL 本轮固定的业务统计截止时刻；重试沿用原值。 */
    private java.time.Instant sqlAsOf;
    /** 带占位符的 SQL 文本，业务值通过参数绑定。 */
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private String sql;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private java.util.List<Object> sqlParameters;
    private Integer protocolVersion;
    private com.commerce.dataagent.domain.dto.agent.ChatIntent intent;
    private com.commerce.dataagent.domain.dto.agent.ChatAction action;
    private com.commerce.dataagent.domain.dto.agent.OutputPreference outputPreference;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private com.commerce.dataagent.domain.dto.agent.ExecutionStatus executionStatus;
    /** 本次查询采用的计算口径说明，不能代替服务端校验。 */
    private String calculation;
    /** 实际只读查询取得的列、数据行和执行元数据。 */
    private com.commerce.dataagent.domain.dto.sql.SqlResult sqlResult;
    /** 历史轮次标识，用于查看快照和提交失败重试。 */
    private Long id;
    /** 本轮唯一运行标识，同时关联会话执行权和审计记录。 */
    private String runId;
    /** 被重试的原失败轮次标识；普通提问为空。 */
    private Long retryOf;
    /** 用户当前轮次提交的自然语言问题。 */
    private String question;
    /** 本轮固定的知识与指标规则版本，避免发布切换影响进行中的查询。 */
    private String releaseVersion;
    /** 该轮次最终的处理路线，不等同于订单业务状态。 */
    private String status;
    /** 面向用户的答案、澄清提示或受控错误说明。 */
    private String message;
    /** 本轮执行耗时，单位毫秒。 */
    private long durationMs;
    /** 该记录的创建 UTC 时刻。 */
    private java.time.Instant createdAt;
    /** 固定指标模式该轮解析得到的条件快照；SQL 轮次可为空。 */
    private AgentConditionsVO conditions;
    /** 仍待用户补充或澄清的条件键。 */
    private java.util.List<String> pendingFields;
    /** 本轮召回的同版知识证据，供解析、校验和答案解释使用。 */
    private java.util.List<AgentEvidenceVO> evidence;
    /** 本轮实际经过的 Graph 节点名称，按执行顺序记录。 */
    private java.util.List<String> path;
    /** 本轮经营查询的结果快照，用于组织答案和历史展示。 */
    private com.commerce.dataagent.domain.vo.AnalyticsDashboardVO dashboard;
}
