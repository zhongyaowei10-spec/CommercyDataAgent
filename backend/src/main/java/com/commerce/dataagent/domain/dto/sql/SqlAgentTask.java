package com.commerce.dataagent.domain.dto.sql;
import lombok.*;
import java.util.*;

/** 版本化结构协议；值仍须经过服务端校验。 */
@Data
@NoArgsConstructor
public class SqlAgentTask {
    private Integer protocolVersion;
    private String runId;
    private String question;
    private String goal;
    private com.commerce.dataagent.domain.dto.agent.AgentConditions conditions;
    private List<SqlTaskFilter> filters = new ArrayList<>();
    private List<String> requiredFacts = new ArrayList<>();
    private String releaseVersion;
    private String schemaVersion;
    private java.time.Instant asOf;
    private long remainingMillis;
    private SqlCatalogSnapshot catalog;
    private List<com.commerce.dataagent.domain.dto.agent.ChatMessage> history = new ArrayList<>();
}
