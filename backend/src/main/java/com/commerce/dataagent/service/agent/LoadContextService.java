package com.commerce.dataagent.service.agent;

import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import com.commerce.dataagent.security.AnalyticsPermissions;
import com.commerce.dataagent.security.KnowledgePermissions;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/** 在依赖调用前再次确认身份，恢复已认证的会话身份。 */
@Service
public class LoadContextService {
    private final AnalyticsMapper analytics;
    public LoadContextService(AnalyticsMapper analytics) { this.analytics = analytics; }

    /** 图节点 loadContext：复核运行身份；会话条件已由入口载入，此节点不保存上下文。 */
    public void apply(AgentRunState run) {
        String name = AnalyticsPermissions.requireOperator();
        if (!name.equals(run.getOwnerName())) {
            throw new AccessDeniedException("会话归属不匹配。");
        }
        if (run.getTrial()) { KnowledgePermissions.requireAdmin(); }
    }
}
