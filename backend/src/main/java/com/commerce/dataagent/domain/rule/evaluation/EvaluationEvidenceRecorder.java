package com.commerce.dataagent.domain.rule.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.*;
import com.commerce.dataagent.domain.entity.KnowledgeEntry;
import com.commerce.dataagent.domain.vo.KnowledgeSearchVO;
import java.util.*;

/** 专用采集不接收模型候选，过滤失败条目只记录ID和原因。 */
public final class EvaluationEvidenceRecorder {
    private EvaluationEvidenceRecorder() { }

    public static List<KnowledgeEntry> search(EvaluationRunContext context, String domain, String phase,
            String query, int k, String version, List<KnowledgeSearchVO> raw, Map<String,KnowledgeEntry> allowed) {
        EvaluationRetrievalTrace trace = trace(domain, phase, "VECTOR", query, k);
        Set<String> seen = new HashSet<>();
        List<KnowledgeEntry> accepted = new ArrayList<>();
        for (int i=0;i<raw.size();i++) {
            KnowledgeSearchVO candidate = raw.get(i);
            EvaluationRetrievedHit hit = new EvaluationRetrievedHit();
            hit.setRank(i+1); hit.setEntryId(candidate.getEntryId()); hit.setVersion(candidate.getVersion());
            hit.setScore(candidate.getScore());
            hit.setDistance(candidate.getDistance());hit.setSpaceId(candidate.getSpaceId());
            KnowledgeEntry entry = allowed.get(candidate.getEntryId());
            if (!version.equals(candidate.getVersion())) {
                hit.setReason("WRONG_VERSION");
            } else if (entry == null || !entry.getEnabled()) {
                hit.setReason("UNAUTHORIZED_OR_DISABLED");
            } else if (i >= k) {
                hit.setReason("BEYOND_K");
            } else if (!seen.add(candidate.getEntryId())) {
                hit.setReason("DUPLICATE");
            } else {
                hit.setReason("ACCEPTED"); body(hit, entry); accepted.add(entry);
            }
            trace.getHits().add(hit);
        }
        context.getRetrievals().add(trace);
        return accepted;
    }

    public static void entries(EvaluationRunContext context, String domain, String phase, String source,
            String query, int k, String version, List<KnowledgeEntry> entries) {
        if (context == null) { return; }
        EvaluationRetrievalTrace trace = trace(domain, phase, source, query, k);
        Set<String> seen = new HashSet<>();
        for (KnowledgeEntry entry : entries) {
            if (!seen.add(entry.getEntryId())) { continue; }
            EvaluationRetrievedHit hit = new EvaluationRetrievedHit();
            hit.setRank(trace.getHits().size()+1); hit.setEntryId(entry.getEntryId());
            hit.setVersion(version); hit.setReason("ACCEPTED"); body(hit, entry);
            trace.getHits().add(hit);
        }
        context.getRetrievals().add(trace);
    }

    public static void failure(EvaluationRunContext context,String domain,String phase,String query,int k) {
        if (context == null) { return; }
        EvaluationRetrievalTrace trace = trace(domain,phase,"VECTOR",query,k);
        trace.setStatus("ERROR");trace.setErrorCode("RETRIEVAL_UNAVAILABLE");
        context.getRetrievals().add(trace);
    }

    private static EvaluationRetrievalTrace trace(String domain, String phase, String source, String query, int k) {
        EvaluationRetrievalTrace trace = new EvaluationRetrievalTrace();
        trace.setDomain(domain); trace.setPhase(phase); trace.setSource(source); trace.setQuery(query); trace.setRequestedK(k);
        return trace;
    }

    private static void body(EvaluationRetrievedHit hit, KnowledgeEntry entry) {
        hit.setKnowledgeType(entry.getKnowledgeType()); hit.setTitle(entry.getTitle());
        hit.setBody(entry.getBody()); hit.setTargetId(entry.getTargetId());
    }
}
