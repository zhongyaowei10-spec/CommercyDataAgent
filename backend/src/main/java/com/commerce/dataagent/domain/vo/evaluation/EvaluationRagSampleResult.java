package com.commerce.dataagent.domain.vo.evaluation;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 单题四项 RAG 指标及适用性；不适用的指标不赋伪零值。 */
@Data
public class EvaluationRagSampleResult {
    /** SUCCESS、NOT_APPLICABLE 或 ERROR。 */
    private String status;
    /** COMPUTED、UNLABELLED、AUDITED_EMPTY 或 RETRIEVAL_ERROR。 */
    private String applicabilityReason;
    private Integer requestedK;
    private List<String> returnedIds = new ArrayList<>();
    private int actualReturnedCount;
    private BigDecimal recall;
    private BigDecimal precision;
    private BigDecimal mrr;
    /** Recall 命中相关组数与标准相关组数，供报告展示有效分母。 */
    private Integer recallHits;
    private Integer recallTotal;
    /** Precision 命中相关条目数与去重后实际返回条目数。 */
    private Integer precisionHits;
    private Integer precisionTotal;
    /** MRR 首个相关条目的 1 起始排名；无相关命中为 null。 */
    private Integer firstRelevantRank;
    /** 必需知识是否全部命中；未设置必需组时为 null（N/A）。 */
    private Boolean requiredComplete;
    /** 已审核无相关知识样本中出现的无关返回条数。 */
    private int unrelatedRecallCount;
}
