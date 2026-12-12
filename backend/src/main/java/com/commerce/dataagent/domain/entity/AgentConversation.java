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
    /** 问数模式：METRIC 使用固定指标，SQL 使用受控 SQL 查询。 */
    private String mode = "METRIC";
    /** 会话的数据库主键，隔离不同问数上下文。 */
    private Long id;
    /** 会话所属后台账号标识，用于归属校验。 */
    private long ownerId;
    /** 会话创建时的初始条件快照 JSON。 */
    private String initialJson;
    /** 已确认条件的持久化 JSON，成功的固定指标查询后才推进。 */
    private String confirmedJson;
    /** 待澄清条件的持久化 JSON，不替代已确认条件。 */
    private String draftJson;
    /** 未确认字段的持久化快照，不得直接作为已确认查询条件执行。 */
    private String pendingJson;
    /** 运行租约令牌仅用于任务抢占，不得写入日志或返回接口。 */
    private String runToken;
    /** 该记录的创建 UTC 时刻。 */
    private java.time.Instant createdAt;
}
