package com.commerce.dataagent.service.agent;

import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.domain.vo.KnowledgeSearchVO;
import com.commerce.dataagent.domain.vo.agent.AgentEvidenceVO;
import com.commerce.dataagent.integration.vector.KnowledgeVectorIndex;
import com.commerce.dataagent.mapper.KnowledgeMapper;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** 精确映射和有界语义召回始终读取本轮固定的发布快照。 */
@Service
public class AgentKnowledgeService {
    private static final Set<String> TYPES = Set.of("BUSINESS_ALIAS", "METRIC_DEFINITION", "FIELD_DEFINITION", "QUESTION_EXAMPLE");
    private final KnowledgeMapper mapper;
    private final KnowledgeVectorIndex index;

    public AgentKnowledgeService(KnowledgeMapper mapper, KnowledgeVectorIndex index) {
        this.mapper = mapper;
        this.index = index;
    }

    /** 知识召回：组合精确别名和同版向量结果，写入本轮证据及降级标志，不保存会话上下文。 */
    public void recall(AgentRunState run) {
        String normalized = run.getQuestion().toLowerCase(Locale.ROOT).replaceAll("[\\s\\p{P}]", "");
        Map<String, AgentEvidenceVO> evidence = new LinkedHashMap<>();
        Set<String> exact = new LinkedHashSet<>();
        List<KnowledgeEntry> aliases = mapper.exactAliases(run.getReleaseVersion(), normalized);
        for (KnowledgeEntry alias : aliases) {
            exact.add(alias.getTargetId());
            evidence.put(alias.getEntryId(), evidence(alias, run.getReleaseVersion(), "EXACT_ALIAS"));
        }
        if (exact.size() == 1) {
            run.setExactMetric(exact.iterator().next());
        }
        try {
            KnowledgeBuildPO build = null;
            if (!run.getTrial()) {
                build = mapper.releaseIndex(run.getReleaseVersion(), index.modelId(), index.dimensions());
            }
            if (build == null || !"INDEXED".equals(build.getStatus())) {
                build = mapper.build(run.getReleaseVersion());
            }
            if (build == null || !"INDEXED".equals(build.getStatus())) {
                run.setRetrievalFailed(true);
            } else {
                List<KnowledgeSearchVO> found = index.search(build, run.getQuestion(), null, 8);
                // 向量只提供候选 ID；正文和类型重新取自同版 MySQL，杜绝错误元数据成为证据。
                Map<String, KnowledgeEntry> released = new LinkedHashMap<>();
                for (KnowledgeEntry entry : mapper.releaseEntries(run.getReleaseVersion())) {
                    released.put(entry.getEntryId(), entry);
                }
                for (KnowledgeSearchVO item : found) {
                    KnowledgeEntry entry = released.get(item.getEntryId());
                    if (run.getReleaseVersion().equals(item.getVersion()) && entry != null && TYPES.contains(entry.getKnowledgeType())) {
                        evidence.putIfAbsent(entry.getEntryId(), evidence(entry, run.getReleaseVersion(), "MILVUS"));
                    }
                }
            }
        } catch (RuntimeException failure) {
            run.setRetrievalFailed(true);
        }
        run.setEvidence(new java.util.ArrayList<>(evidence.values()));
    }

    /** 证据组装：将已发布条目转换为带版本与来源的解释证据，供本轮答案和历史快照引用。 */
    public AgentEvidenceVO evidence(KnowledgeEntry entry, String version, String source) {
        AgentEvidenceVO result = new AgentEvidenceVO();
        result.setEntryId(entry.getEntryId());
        result.setKnowledgeType(entry.getKnowledgeType());
        result.setTitle(entry.getTitle());
        result.setBody(entry.getBody());
        result.setTargetId(entry.getTargetId());
        result.setVersion(version);
        result.setSource(source);
        return result;
    }
}
