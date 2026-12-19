package com.commerce.dataagent.domain.vo.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.EvaluationRunContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 单次评测报告：冻结配置、标准审核信息、汇总指标与逐题证据。 */
@Data
public class EvaluationReportVO {
    private EvaluationRunVO run;
    private EvaluationStandardVO standard;
    private EvaluationRunContext context;
    private EvaluationBusinessSummary business;
    private EvaluationFaithfulnessSummaryVO faithfulness;
    private List<EvaluationRagSourceVO> ragSources = new ArrayList<>();
    /** 报告展示的四项 RAG 指标公式说明。 */
    private String formula;
    /** 按 D6 计算的有效质量状态：PASS、FAIL 或 INCOMPLETE。 */
    private String qualityStatus;
    private Instant generatedAt;
    private List<EvaluationSampleReportVO> samples = new ArrayList<>();
}
