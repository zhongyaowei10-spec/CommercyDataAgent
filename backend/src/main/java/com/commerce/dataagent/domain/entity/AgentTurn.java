package com.commerce.dataagent.domain.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class AgentTurn {
    private Long id;
    private long conversationId;
    private String runId;
    private Long retryOf;
    private String question;
    private String releaseVersion;
    private String status;
    private long durationMs;
    private String snapshotJson;
    private java.time.Instant createdAt;
}

