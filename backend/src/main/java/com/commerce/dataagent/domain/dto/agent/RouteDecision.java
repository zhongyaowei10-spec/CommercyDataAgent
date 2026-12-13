package com.commerce.dataagent.domain.dto.agent;

/**
 * Graph 的服务端路由结果：QUERY 进入查询节点，EXPLAIN 仅解释口径，CLARIFY 等待补充条件，
 * MISSING_DATA 表示缺少必要事实，RETRYABLE_FAILURE 表示本轮依赖失败；各分支最终均保存轮次快照。
 */
public enum RouteDecision {
    CHAT, SQL_GENERATED, QUERY, EXPLAIN, CLARIFY, MISSING_DATA, RETRYABLE_FAILURE
}
