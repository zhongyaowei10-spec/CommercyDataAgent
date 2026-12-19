package com.commerce.dataagent.domain.vo.evaluation;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 单题经营结果比较结论；结果相同但条件错误时 resultMatch 为 true，endToEndPass 为 false。 */
@Data
public class EvaluationComparisonResult {
    private boolean columnsMatch;
    private boolean rowsMatch;
    private boolean orderMatch;
    private boolean truncated;
    /** 列、行、排序与截断均符合；不含条件判定。 */
    private boolean resultMatch;
    /** 条件比较结论；未提供实际 SQL 时为 null（未验证）。 */
    private Boolean conditionsMatch;
    /** 结果匹配且条件未被判错时的端到端基础结论。 */
    private boolean endToEndPass;
    private List<String> failureCodes = new ArrayList<>();
    private List<EvaluationResultDifference> differences = new ArrayList<>();
    private int expectedRowCount;
    private int actualRowCount;
}
