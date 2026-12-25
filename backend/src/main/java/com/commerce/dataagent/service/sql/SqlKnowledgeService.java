package com.commerce.dataagent.service.sql;

import com.commerce.dataagent.domain.dto.agent.AgentRunState;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.domain.po.KnowledgeBuildPO;
import com.commerce.dataagent.domain.vo.KnowledgeSearchVO;
import com.commerce.dataagent.domain.vo.agent.AgentEvidenceVO;
import com.commerce.dataagent.integration.vector.KnowledgeVectorIndex;
import com.commerce.dataagent.mapper.KnowledgeMapper;
import com.commerce.dataagent.domain.dto.sql.SqlToolRequest;
import com.commerce.dataagent.domain.rule.sql.SqlToolPolicy;
import com.commerce.dataagent.domain.dto.evaluation.EvaluationRunContext;
import com.commerce.dataagent.domain.rule.evaluation.EvaluationEvidenceRecorder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** 精确映射和有界语义召回始终读取本轮固定的发布快照。 */
@Service
public class SqlKnowledgeService {
    private static final Set<String> TYPES = Set.of("BUSINESS_ALIAS", "METRIC_DEFINITION", "FIELD_DEFINITION", "QUESTION_EXAMPLE");
    private final KnowledgeMapper mapper;
    private final KnowledgeVectorIndex index;

    public SqlKnowledgeService(KnowledgeMapper mapper, KnowledgeVectorIndex index) {
        this.mapper = mapper;
        this.index = index;
    }

    public String spaceId() { return index.spaceId(); }
    public void verifySpace(String expected) {
        if (!java.util.Objects.equals(expected,index.spaceId())) { throw new IllegalStateException("本轮冻结知识空间已变化。"); }
    }

    /** 知识召回：组合精确别名和同版向量结果，写入本轮证据及降级标志，不保存会话上下文。 */
    public void recall(AgentRunState run) {
        String normalized = run.getQuestion().toLowerCase(Locale.ROOT).replaceAll("[\\s\\p{P}]", "");
        Map<String, AgentEvidenceVO> evidence = new LinkedHashMap<>();
        Set<String> exact = new LinkedHashSet<>();
        EvaluationRunContext evaluation = run.getEvaluationContext();
        List<KnowledgeEntry> aliases = mapper.exactAliases(run.getReleaseVersion(), normalized);
        EvaluationEvidenceRecorder.entries(evaluation, "BUSINESS", "INITIAL", "EXACT_ALIAS", run.getQuestion(),
                evaluation == null ? 8 : evaluation.getTopK(), run.getReleaseVersion(), aliases);
        for (KnowledgeEntry alias : aliases) {
            exact.add(alias.getTargetId());
            evidence.put(alias.getEntryId(), evidence(alias, run.getReleaseVersion(), "EXACT_ALIAS"));
        }
        if (exact.size() == 1) {
            run.setExactMetric(exact.iterator().next());
        }
        try {
            KnowledgeBuildPO build = null;
            if (!run.getTrial() || evaluation != null) {
                build = mapper.releaseIndex(run.getReleaseVersion(), index.modelId(), index.dimensions(), index.spaceId());
            }
            if (build == null || !"INDEXED".equals(build.getStatus())) {
                build = mapper.build(run.getReleaseVersion());
            }
            if (evaluation != null) {
                verifyBuild(build, evaluation);
            }
            if (build == null || !"INDEXED".equals(build.getStatus())) {
                run.setRetrievalFailed(true);
            } else {
                int k = evaluation == null ? 8 : evaluation.getTopK();
                List<KnowledgeSearchVO> found = index.search(build, run.getQuestion(), null, k);
                // 向量只提供候选 ID；正文和类型重新取自同版 PostgreSQL，杜绝错误元数据成为证据。
                Map<String, KnowledgeEntry> released = new LinkedHashMap<>();
                for (KnowledgeEntry entry : mapper.releaseEntries(run.getReleaseVersion())) {
                    if (evaluation == null || (entry.getEnabled() && TYPES.contains(entry.getKnowledgeType()))) {
                        released.put(entry.getEntryId(), entry);
                    }
                }
                if (evaluation != null) {
                    for (KnowledgeEntry entry : EvaluationEvidenceRecorder.search(evaluation, "BUSINESS", "INITIAL",
                            run.getQuestion(), k, run.getReleaseVersion(), found, released)) {
                        evidence.putIfAbsent(entry.getEntryId(), evidence(entry, run.getReleaseVersion(), "PGVECTOR"));
                    }
                } else {
                for (KnowledgeSearchVO item : found) {
                    KnowledgeEntry entry = released.get(item.getEntryId());
                    if (run.getReleaseVersion().equals(item.getVersion()) && entry != null && TYPES.contains(entry.getKnowledgeType())) {
                        evidence.putIfAbsent(entry.getEntryId(), evidence(entry, run.getReleaseVersion(), "PGVECTOR"));
                    }
                }
                }
            }
        } catch (RuntimeException failure) {
            EvaluationEvidenceRecorder.failure(evaluation,"BUSINESS","INITIAL",run.getQuestion(),
                    evaluation == null ? 8 : evaluation.getTopK());
            run.setRetrievalFailed(true);
        }
        run.setEvidence(new java.util.ArrayList<>(evidence.values()));
        if (evaluation != null) {
            List<KnowledgeEntry> merged = new ArrayList<>();
            for (AgentEvidenceVO value : run.getEvidence()) {
                merged.add(new KnowledgeEntry(value.getEntryId(), value.getKnowledgeType(), value.getTitle(),
                        value.getBody(), value.getTargetId(), null, true));
            }
            EvaluationEvidenceRecorder.entries(evaluation, "BUSINESS", "INITIAL", "MERGED",
                    run.getQuestion(), evaluation.getTopK(), run.getReleaseVersion(), merged);
        }
    }

    /** 补查仅接收发布版本的候选 ID，正文、类别和目标由同版发布表决定。 */
    public List<KnowledgeEntry> searchBusinessKnowledge(String version, SqlToolRequest.Arguments args) {
        return searchBusinessKnowledge(version, args, null);
    }

    public List<KnowledgeEntry> searchBusinessKnowledge(String version, SqlToolRequest.Arguments args, EvaluationRunContext evaluation) {
        try {
            return searchBusiness(version,args,evaluation);
        } catch (RuntimeException unavailable) {
            EvaluationEvidenceRecorder.failure(evaluation,"BUSINESS","TOOL",args.query(),
                    evaluation == null ? 20 : Math.min(evaluation.getTopK(),20));
            throw unavailable;
        }
    }

    private List<KnowledgeEntry> searchBusiness(String version, SqlToolRequest.Arguments args, EvaluationRunContext evaluation) {
        int limit = SqlToolPolicy.businessLimit(args);
        String question = args.query().strip();
        String normalized = question.toLowerCase(Locale.ROOT).replaceAll("[\\s\\p{P}]", "");
        Set<String> ids = new LinkedHashSet<>();
        List<KnowledgeEntry> exactMatches = new ArrayList<>();
        if (args.types().contains("BUSINESS_ALIAS")) {
            exactMatches.addAll(mapper.exactAliases(version, normalized));
            for (KnowledgeEntry alias : exactMatches) {
                ids.add(alias.getEntryId());
            }
        }
        KnowledgeBuildPO build = mapper.releaseIndex(version, index.modelId(), index.dimensions(), index.spaceId());
        if (build == null || !"INDEXED".equals(build.getStatus())) {
            build = mapper.build(version);
        }
        if (build == null || !version.equals(build.getVersion()) || !"INDEXED".equals(build.getStatus())) {
            throw new IllegalStateException("本轮知识索引不可用。");
        }
        String type = args.types().size() == 1 ? args.types().getFirst() : null;
        if (evaluation != null) {
            verifyBuild(build, evaluation);
        }
        int k = evaluation == null ? 20 : Math.min(evaluation.getTopK(), 20);
        List<KnowledgeSearchVO> raw = index.search(build, question, type, k);
        if (evaluation == null) {
            for (KnowledgeSearchVO hit : raw) {
                if (version.equals(hit.getVersion())) { ids.add(hit.getEntryId()); }
            }
        }
        Map<String, KnowledgeEntry> entries = new LinkedHashMap<>();
        for (KnowledgeEntry entry : mapper.releaseEntries(version)) {
            if (entry.getEnabled() && args.types().contains(entry.getKnowledgeType())) {
                entries.put(entry.getEntryId(), entry);
            }
        }
        if (evaluation != null) {
            if (args.types().contains("BUSINESS_ALIAS")) {
                EvaluationEvidenceRecorder.entries(evaluation,"BUSINESS","TOOL","EXACT_ALIAS",question,limit,version,exactMatches);
            }
            for (KnowledgeEntry entry : EvaluationEvidenceRecorder.search(evaluation, "BUSINESS", "TOOL", question, k, version, raw, entries)) {
                ids.add(entry.getEntryId());
            }
        }
        List<KnowledgeEntry> result = new ArrayList<>();
        for (String id : ids) {
            KnowledgeEntry entry = entries.get(id);
            if (entry != null) {
                result.add(new KnowledgeEntry(id, entry.getKnowledgeType(), entry.getTitle(), entry.getBody(),
                        entry.getTargetId(), null, true));
                if (result.size() == limit) {
                    break;
                }
            }
        }
        EvaluationEvidenceRecorder.entries(evaluation, "BUSINESS", "TOOL", "MERGED", question,
                limit, version, result);
        return result;
    }

    private void verifyBuild(KnowledgeBuildPO build, EvaluationRunContext context) {
        if (build == null || !"INDEXED".equals(build.getStatus())
                || !context.getKnowledgeIndexVersion().equals(build.getVersion())
                || !context.getEmbeddingId().equals(index.modelId())
                || context.getEmbeddingDimensions() != index.dimensions()
                || !context.getKnowledgeSpaceId().equals(index.spaceId())) {
            throw new IllegalStateException("评测知识索引身份已变化。");
        }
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
