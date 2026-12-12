package com.commerce.dataagent.service.agent;

import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import com.commerce.dataagent.security.AnalyticsPermissions;
import com.commerce.dataagent.security.KnowledgePermissions;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/** 在依赖调用前再次确认身份，并为本轮固定生效版或管理员候选版。 */
@Service
public class LoadContextService {
    private final AnalyticsMapper analytics;
    public LoadContextService(AnalyticsMapper analytics) { this.analytics = analytics; }

    /** 图节点 loadContext：复核运行身份并固定本轮规则版本；会话条件已由入口载入，此节点不保存上下文。 */
    public void apply(AgentRunState run) {
        String name = AnalyticsPermissions.requireOperator();
        if (!name.equals(run.getOwnerName())) {
            throw new AccessDeniedException("会话归属不匹配。");
        }
        if (run.getTrial()) {
            KnowledgePermissions.requireAdmin();
        } else {
            run.setReleaseVersion(analytics.activeVersion());
        }
        if (run.getReleaseVersion() == null) {
            throw new IllegalStateException("缺少生效规则版本。");
        }
    }
}
