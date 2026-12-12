package com.commerce.dataagent.domain.entity;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** 问数会话持久化状态，保存已确认条件、待补条件及运行租约。 */
@NoArgsConstructor
@AllArgsConstructor
@Getter
@Setter
public class AgentConversation {
    private String mode = "METRIC";
    private Long id;
    private long ownerId;
    private String initialJson;
    private String confirmedJson;
    private String draftJson;
    /** 未确认字段的持久化快照，不得直接作为已确认查询条件执行。 */
    private String pendingJson;
    /** 运行租约令牌仅用于任务抢占，不得写入日志或返回接口。 */
    private String runToken;
    private java.time.Instant createdAt;
}
