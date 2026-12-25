package com.commerce.dataagent.domain.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 单轮问数记录及历史快照，回看时使用保存的规则版本和结果。 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AgentTurn {
    /** 已保存轮次的数据库主键。 */
    private Long id;
    /** 所属会话标识，用于上下文隔离和轮次归档。 */
    private long conversationId;
    /** 本轮唯一运行标识，同时关联会话执行权和审计记录。 */
    private String runId;
    /** 被重试的原失败轮次标识；普通提问为空。 */
    private Long retryOf;
    /** 用户当前轮次提交的自然语言问题。 */
    private String question;
    /** 本轮固定的知识与指标规则版本，避免发布切换影响进行中的查询。 */
    private String releaseVersion;
    /** 轮次结束时的服务端路线，如 QUERY、CLARIFY 或 RETRYABLE_FAILURE。 */
    private String status;
    /** 本轮执行耗时，单位毫秒。 */
    private long durationMs;
    /** 保存当轮条件、证据与结果，历史回看不重新计算。 */
    private String snapshotJson;
    /** 可选外部 W3C traceId 关联，不与外部观测生命周期绑定。 */
    private String traceId;
    /** 该记录的创建 UTC 时刻。 */
    private java.time.Instant createdAt;
}
