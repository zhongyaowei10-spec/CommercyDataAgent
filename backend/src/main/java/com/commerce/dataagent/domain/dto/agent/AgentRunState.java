package com.commerce.dataagent.domain.dto.agent;

import lombok.Getter;
import lombok.Setter;

/** 单轮独立运行状态；图内复制与持久化均使用快照，不能作为跨轮可变缓存。 */
@Getter
@Setter
public class AgentRunState {
    private long startedNanos;
    private boolean sqlMode;
    private java.time.Instant sqlAsOf;
    private String schemaVersion;
    private com.commerce.dataagent.domain.dto.sql.SqlCatalogSnapshot sqlCatalog;
    private com.commerce.dataagent.domain.dto.sql.SqlCandidate sqlCandidate;
    private com.commerce.dataagent.domain.dto.sql.ValidatedSql validatedSql;
    private com.commerce.dataagent.domain.dto.sql.SqlResult sqlResult;
    private long conversationId;
    private String runId;
    private long ownerId;
    private String ownerName;
    private String releaseVersion;
    private String question;
    private Long retryOf;
    /** 试算运行不得覆盖正式会话的确认条件和历史轮次。 */
    private boolean trial;
    private AgentConditions confirmed = new AgentConditions();
    private AgentConditions draft;
    private AgentConditions resolved;
    private java.util.List<String> pendingFields = new java.util.ArrayList<>();
    private java.util.List<com.commerce.dataagent.domain.vo.agent.AgentEvidenceVO> evidence = new java.util.ArrayList<>();
    private String exactMetric;
    private boolean retrievalFailed;
    private AgentIntentCandidate candidate;
    private String failureCode;
    private com.commerce.dataagent.domain.dto.agent.RouteDecision route;
    private com.commerce.dataagent.domain.vo.AnalyticsDashboardVO dashboard;
    private String message;
    private java.util.List<String> path = new java.util.ArrayList<>();
    private java.time.Instant startedAt;
    /** 本轮执行耗时，单位毫秒。 */
    private long durationMs;
    private Long turnId;
}
