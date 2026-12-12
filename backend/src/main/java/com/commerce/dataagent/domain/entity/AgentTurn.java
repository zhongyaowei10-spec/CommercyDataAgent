package com.commerce.dataagent.domain.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 单轮问数记录及历史快照，回看时使用保存的规则版本和结果。 */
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
    /** 本轮执行耗时，单位毫秒。 */
    private long durationMs;
    /** 保存当轮条件、证据与结果，历史回看不重新计算。 */
    private String snapshotJson;
    private java.time.Instant createdAt;
}
