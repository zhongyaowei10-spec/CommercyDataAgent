package com.commerce.dataagent.domain.vo.evaluation;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 隔离事实库中的 SQL 审计关联摘要。 */
@Data
public class EvaluationAuditVO {
    private String baselineId;
    private String agentRunId;
    private Long conversationId;
    private Long turnId;
    private String normalizedSql;
    private List<Object> parameters = new ArrayList<>();
    private String validationStatus;
    private String errorCode;
    private Instant executedAt;
    private Long durationMs;
    private Integer rowCount;
    private Boolean truncated;
    private String modelId;
    private String promptVersion;
}
