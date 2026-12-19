package com.commerce.dataagent.domain.vo.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.EvaluationReferenceContract;
import com.commerce.dataagent.domain.dto.sql.SqlResult;
import com.commerce.dataagent.domain.vo.agent.AgentConditionsVO;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 单题逐项报告：标准/实际结果、条件差异、召回、审计、评分与尝试历史。 */
@Data
public class EvaluationSampleReportVO {
    private String caseKey;
    private String question;
    private String expectedBehavior;
    private String split;
    private List<List<String>> relevantKnowledgeGroups;
    private List<List<String>> requiredKnowledgeGroups;
    private String referenceAnswer;
    private String sampleStatus;
    private String actualRoute;
    private boolean queryExecuted;
    private boolean executionSucceeded;
    private Long executionAttemptId;
    private Integer executionAttemptNo;
    private String executionAttemptStatus;
    private String executionErrorCode;
    private String scoringAttemptStatus;
    private Integer scoringAttemptNo;
    private String scoringStatus;
    private String scoringReason;
    private BigDecimal faithfulnessScore;
    private boolean scoringError;
    private String sql;
    private List<Object> sqlParameters = new ArrayList<>();
    private String calculation;
    private String message;
    private AgentConditionsVO conditions;
    private SqlResult sqlResult;
    private Long durationMs;
    private EvaluationAuditVO audit;
    private EvaluationReferenceContract reference;
    private String referenceStatus;
    private String referenceErrorCode;
    private Boolean baselineError;
    private EvaluationComparisonResult comparison;
    private List<EvaluationSampleRetrievalVO> retrievals = new ArrayList<>();
    private List<EvaluationAttemptVO> attempts = new ArrayList<>();
}
