package com.commerce.dataagent.domain.dto.evaluation;

import lombok.Data;

/** 单题经营评测结果输入，用于计算执行、结果与端到端指标；未知值用 null 表示未验证。 */
@Data
public class EvaluationBusinessSampleOutcome {
    private String caseKey;
    /** FULL_AGENT 或 RETRIEVAL_ONLY；仅检索样本不进入经营指标分母。 */
    private String mode = "FULL_AGENT";
    private String expectedBehavior;
    private String actualRoute;
    /** 是否实际执行了经营 SQL。 */
    private boolean queryExecuted;
    /** 是否成功返回查询结果（含空结果集）。 */
    private boolean executionSucceeded;
    /** SQL_ONLY 的校验结论；null 表示路由已隐含通过，false 明确判失败。 */
    private Boolean sqlValidationPassed;
    /** 数据结果集是否匹配；参考基线失败时此值不可作为已验证正确。 */
    private Boolean resultMatch;
    /** 条件是否匹配；QUERY 样本端到端通过须显式为 true。 */
    private Boolean conditionsMatch;
    /** 口径解释或判定是否通过；false 表示不通过，null 表示不适用或未要求。 */
    private Boolean explanationMatch;
    /** 参考基线自身执行失败，标记基线 ERROR，不当作 Agent 错误。 */
    private boolean baselineError;
    /** Faithfulness 等评分为 ERROR 或未完成。 */
    private boolean scoringError;
    /** COMPLETED、ERROR、PENDING、RUNNING、CANCELLED 或 INTERRUPTED。 */
    private String sampleStatus = "COMPLETED";
}
