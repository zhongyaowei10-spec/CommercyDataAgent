package com.commerce.dataagent.domain.rule.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.EvaluationRagSampleInput;
import com.commerce.dataagent.domain.dto.evaluation.EvaluationRetrievalTrace;
import com.commerce.dataagent.domain.dto.evaluation.EvaluationRetrievedHit;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationRagMetricStats;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationRagSampleResult;
import com.commerce.dataagent.domain.vo.evaluation.EvaluationRagSummary;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 四项确定性 RAG 指标：Recall@K、Precision@K、MRR@K 与必需知识齐全率。
 *
 * <p>有效返回列表 R 为去重后前 K 条，重复 ID 保留首次出现且不重复计数；存在等价知识组时
 * Recall 按组命中且分母为组数，Precision 统计返回条目中属于任一相关知识组的比例，
 * MRR 取首个相关条目的有效排名倒数。未标注与审核无相关知识均为 N/A，检索 ERROR 与 N/A 分开统计。
 */
public final class EvaluationRagMetrics {
    public static final int MAX_K = 100;
    private static final int SCALE = 12;
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(SCALE);

    public EvaluationRagSampleResult evaluate(EvaluationRagSampleInput input) {
        if (input == null) {
            throw new IllegalArgumentException("检索样本不能为空。");
        }
        EvaluationRagSampleResult result = new EvaluationRagSampleResult();
        result.setRequestedK(input.getK());
        String status = input.getRetrievalStatus() == null ? "SUCCESS" : input.getRetrievalStatus().trim().toUpperCase();
        if (!"SUCCESS".equals(status) && !"ERROR".equals(status)) {
            throw new IllegalArgumentException("检索状态无效。");
        }
        if ("ERROR".equals(status)) {
            // 检索依赖失败即使未取得有效 K 也保持 ERROR，不能伪装成空返回或零分。
            result.setStatus("ERROR");
            result.setApplicabilityReason("RETRIEVAL_ERROR");
            return result;
        }
        if (input.getK() == null || input.getK() < 1 || input.getK() > MAX_K) {
            throw new IllegalArgumentException("检索 K 须为1至100的整数。");
        }
        List<String> effective = effectiveIds(input.getReturnedIds(), input.getK());
        result.setReturnedIds(effective);
        result.setActualReturnedCount(effective.size());
        if (input.getRelevantKnowledgeGroups() == null) {
            result.setStatus("NOT_APPLICABLE");
            result.setApplicabilityReason("UNLABELLED");
            return result;
        }
        List<Set<String>> relevant = groups(input.getRelevantKnowledgeGroups(), "相关知识组");
        if (relevant.isEmpty()) {
            result.setStatus("NOT_APPLICABLE");
            result.setApplicabilityReason("AUDITED_EMPTY");
            result.setUnrelatedRecallCount(effective.size());
            return result;
        }
        Set<String> returned = new LinkedHashSet<>(effective);
        Set<String> relevantIds = new HashSet<>();
        for (Set<String> group : relevant) {
            relevantIds.addAll(group);
        }
        int hitGroups = 0;
        for (Set<String> group : relevant) {
            if (intersects(group, returned)) {
                hitGroups++;
            }
        }
        int relevantEntries = 0;
        for (String entryId : effective) {
            if (relevantIds.contains(entryId)) {
                relevantEntries++;
            }
        }
        result.setStatus("SUCCESS");
        result.setApplicabilityReason("COMPUTED");
        result.setRecall(divide(hitGroups, relevant.size()));
        result.setRecallHits(hitGroups);
        result.setRecallTotal(relevant.size());
        if (effective.isEmpty()) {
            result.setPrecision(ZERO);
        } else {
            result.setPrecision(divide(relevantEntries, effective.size()));
        }
        result.setPrecisionHits(relevantEntries);
        result.setPrecisionTotal(effective.size());
        BigDecimal reciprocalRank = ZERO;
        for (int index = 0; index < effective.size(); index++) {
            if (relevantIds.contains(effective.get(index))) {
                reciprocalRank = BigDecimal.ONE.divide(BigDecimal.valueOf(index + 1L), SCALE, RoundingMode.HALF_UP);
                result.setFirstRelevantRank(index + 1);
                break;
            }
        }
        result.setMrr(reciprocalRank);
        List<Set<String>> required = input.getRequiredKnowledgeGroups() == null
                ? new ArrayList<>() : groups(input.getRequiredKnowledgeGroups(), "必需知识组");
        if (!required.isEmpty()) {
            result.setRequiredComplete(requiredComplete(relevant, required, returned));
        }
        return result;
    }

    /** 从真实检索证据计算：只取 ACCEPTED 条目，按原始排名排序，检索 ERROR 保留为错误。 */
    public EvaluationRagSampleResult fromTrace(EvaluationRetrievalTrace trace, List<List<String>> relevantGroups,
            List<List<String>> requiredGroups) {
        if (trace == null) {
            throw new IllegalArgumentException("检索证据不能为空。");
        }
        EvaluationRagSampleInput input = new EvaluationRagSampleInput();
        input.setK(trace.getRequestedK());
        input.setRetrievalStatus("ERROR".equals(trace.getStatus()) ? "ERROR" : "SUCCESS");
        input.setRelevantKnowledgeGroups(relevantGroups);
        input.setRequiredKnowledgeGroups(requiredGroups);
        List<EvaluationRetrievedHit> hits = new ArrayList<>();
        if (trace.getHits() != null) {
            for (EvaluationRetrievedHit hit : trace.getHits()) {
                if (hit != null && "ACCEPTED".equals(hit.getReason())) {
                    hits.add(hit);
                }
            }
        }
        hits.sort(Comparator.comparingInt(EvaluationRetrievedHit::getRank));
        List<String> accepted = new ArrayList<>();
        for (EvaluationRetrievedHit hit : hits) {
            accepted.add(hit.getEntryId());
        }
        input.setReturnedIds(accepted);
        return evaluate(input);
    }

    public EvaluationRagSummary summarize(List<EvaluationRagSampleResult> samples) {
        if (samples == null) {
            throw new IllegalArgumentException("样本结果不能为空。");
        }
        List<EvaluationRagSampleResult> values = new ArrayList<>(samples);
        EvaluationRagSummary summary = new EvaluationRagSummary();
        summary.setSampleCount(values.size());
        summary.setRecall(metricStats(values, "RECALL"));
        summary.setPrecision(metricStats(values, "PRECISION"));
        summary.setMrr(metricStats(values, "MRR"));
        summary.setRequiredCompleteness(requiredStats(values));
        return summary;
    }

    private EvaluationRagMetricStats metricStats(List<EvaluationRagSampleResult> samples, String metric) {
        EvaluationRagMetricStats stats = new EvaluationRagMetricStats();
        BigDecimal sum = BigDecimal.ZERO;
        int applicable = 0;
        for (EvaluationRagSampleResult sample : samples) {
            if ("ERROR".equals(sample.getStatus())) {
                stats.setErrorCount(stats.getErrorCount() + 1);
                continue;
            }
            BigDecimal value = switch (metric) {
                case "RECALL" -> sample.getRecall();
                case "PRECISION" -> sample.getPrecision();
                default -> sample.getMrr();
            };
            if (value == null) {
                stats.setNotApplicableCount(stats.getNotApplicableCount() + 1);
                continue;
            }
            applicable++;
            sum = sum.add(value);
        }
        stats.setApplicableCount(applicable);
        if (applicable > 0) {
            stats.setValue(sum.divide(BigDecimal.valueOf(applicable), SCALE, RoundingMode.HALF_UP));
        }
        return stats;
    }

    private EvaluationRagMetricStats requiredStats(List<EvaluationRagSampleResult> samples) {
        EvaluationRagMetricStats stats = new EvaluationRagMetricStats();
        int applicable = 0;
        int complete = 0;
        for (EvaluationRagSampleResult sample : samples) {
            if ("ERROR".equals(sample.getStatus())) {
                stats.setErrorCount(stats.getErrorCount() + 1);
                continue;
            }
            if (sample.getRequiredComplete() == null) {
                stats.setNotApplicableCount(stats.getNotApplicableCount() + 1);
                continue;
            }
            applicable++;
            if (sample.getRequiredComplete()) {
                complete++;
            }
        }
        stats.setApplicableCount(applicable);
        stats.setNumerator(complete);
        stats.setDenominator(applicable);
        if (applicable > 0) {
            stats.setValue(divide(complete, applicable));
        }
        return stats;
    }

    private List<String> effectiveIds(List<String> returned, int k) {
        List<String> result = new ArrayList<>();
        if (returned == null) {
            return result;
        }
        Set<String> seen = new HashSet<>();
        for (String entryId : returned) {
            if (entryId == null || entryId.isBlank()) {
                continue;
            }
            if (result.size() >= k) {
                break;
            }
            if (seen.add(entryId)) {
                result.add(entryId);
            }
        }
        return result;
    }

    private List<Set<String>> groups(List<List<String>> raw, String label) {
        List<Set<String>> result = new ArrayList<>();
        for (List<String> group : raw) {
            if (group == null || group.isEmpty()) {
                throw new IllegalArgumentException(label + "不能包含空组。");
            }
            Set<String> members = new LinkedHashSet<>();
            for (String value : group) {
                if (value == null || value.isBlank()) {
                    throw new IllegalArgumentException(label + "不能包含空标识。");
                }
                members.add(value);
            }
            result.add(members);
        }
        return result;
    }

    private boolean requiredComplete(List<Set<String>> relevant, List<Set<String>> required, Set<String> returned) {
        for (Set<String> requiredGroup : required) {
            boolean hit = false;
            for (Set<String> relevantGroup : relevant) {
                // 必需组须落在同一相关等价组内；任一等价成员命中即视为该知识概念已召回。
                if (relevantGroup.containsAll(requiredGroup) && intersects(relevantGroup, returned)) {
                    hit = true;
                    break;
                }
            }
            if (!hit) {
                return false;
            }
        }
        return true;
    }

    private boolean intersects(Set<String> group, Set<String> returned) {
        for (String member : group) {
            if (returned.contains(member)) {
                return true;
            }
        }
        return false;
    }

    private BigDecimal divide(int numerator, int denominator) {
        return BigDecimal.valueOf(numerator).divide(BigDecimal.valueOf(denominator), SCALE, RoundingMode.HALF_UP);
    }
}
