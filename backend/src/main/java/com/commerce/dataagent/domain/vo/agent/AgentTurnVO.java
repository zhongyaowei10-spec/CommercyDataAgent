package com.commerce.dataagent.domain.vo.agent;

import lombok.Getter;
import lombok.Setter;

/** 单轮问数结果快照，回看时不随当前规则或后续对话变化。 */
@Getter
@Setter
public class AgentTurnVO {
    private String schemaVersion;
    private java.time.Instant sqlAsOf;
    private String sql;
    private String calculation;
    private com.commerce.dataagent.domain.dto.sql.SqlResult sqlResult;
    private Long id;
    private String runId;
    private Long retryOf;
    private String question;
    private String releaseVersion;
    private String status;
    private String message;
    /** 本轮执行耗时，单位毫秒。 */
    private long durationMs;
    private java.time.Instant createdAt;
    private AgentConditionsVO conditions;
    private java.util.List<String> pendingFields;
    private java.util.List<AgentEvidenceVO> evidence;
    private java.util.List<String> path;
    private com.commerce.dataagent.domain.vo.AnalyticsDashboardVO dashboard;
}
