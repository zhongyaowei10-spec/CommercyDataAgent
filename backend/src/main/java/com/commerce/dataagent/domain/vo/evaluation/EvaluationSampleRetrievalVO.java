package com.commerce.dataagent.domain.vo.evaluation;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 单题单一检索来源/阶段的原始排名、过滤结论与四项指标。 */
@Data
public class EvaluationSampleRetrievalVO {
    private String domain;
    private String phase;
    private String source;
    private String query;
    private int requestedK;
    private String status;
    private String errorCode;
    private EvaluationRagSampleResult metrics;
    private List<EvaluationRetrievedHitVO> hits = new ArrayList<>();
}
