package com.commerce.dataagent.service.agent;

import com.commerce.dataagent.domain.dto.agent.AgentTurnRequest;
import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.domain.vo.agent.AgentTurnVO;
import com.commerce.dataagent.integration.vector.KnowledgeVectorIndex;
import com.commerce.dataagent.mapper.AnalyticsMapper;
import com.commerce.dataagent.mapper.KnowledgeMapper;
import com.commerce.dataagent.security.KnowledgePermissions;
import com.commerce.dataagent.exception.AnalyticsFailure;
import org.springframework.stereotype.Service;
import java.util.Map;

/** 生效版索引准备与管理员候选试问；不改变生效指针。 */
@Service
public class AgentIndexService {
    private final KnowledgeMapper knowledge;
    private final AnalyticsMapper analytics;
    private final KnowledgeVectorIndex index;
    private final AgentConversationService conversations;
    public AgentIndexService(KnowledgeMapper knowledge, AnalyticsMapper analytics,
            KnowledgeVectorIndex index, AgentConversationService conversations) {
        this.knowledge = knowledge; this.analytics = analytics; this.index = index; this.conversations = conversations;
    }
    public Map<String, Object> prepareActive() {
        KnowledgePermissions.requireAdmin();
        String version = analytics.activeVersion();
        KnowledgeBuildPO build = new KnowledgeBuildPO();
        build.setVersion(version); build.setModelId(index.modelId());
        build.setDimensions(index.dimensions()); build.setCollectionName(index.collectionName());
        index.build(build, knowledge.releaseEntries(version));
        knowledge.indexReady(build);
        return Map.of("version", version, "modelId", build.getModelId(), "dimensions", build.getDimensions(), "status", "INDEXED");
    }
    public AgentTurnVO trial(String version, AgentTurnRequest request) {
        KnowledgePermissions.requireAdmin();
        KnowledgeBuildPO build = knowledge.build(version);
        if (build == null || !"INDEXED".equals(build.getStatus())) {
            throw AnalyticsFailure.invalid("仅可试问已经 INDEXED 的候选。");
        }
        return conversations.trial(version, request);
    }
}
