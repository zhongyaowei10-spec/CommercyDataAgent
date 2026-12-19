package com.commerce.dataagent.domain.vo.evaluation;

import com.commerce.dataagent.domain.dto.evaluation.EvaluationReferenceColumn;
import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/** 参考查询执行结果；参考自身失败标记基线 ERROR，不混同 Agent 执行失败。 */
@Data
public class EvaluationReferenceResult {
    public static final String SUCCESS = "SUCCESS";
    public static final String ERROR = "ERROR";
    public static final String BASELINE_SOURCE = "BASELINE";

    private String status;
    /** 错误来源固定为 BASELINE，成功时为 null。 */
    private String failureSource;
    private String errorCode;
    private boolean baselineError;
    private List<EvaluationReferenceColumn> columns = new ArrayList<>();
    private List<List<Object>> rows = new ArrayList<>();

    public static EvaluationReferenceResult success(List<EvaluationReferenceColumn> columns, List<List<Object>> rows) {
        EvaluationReferenceResult result = new EvaluationReferenceResult();
        result.setStatus(SUCCESS);
        result.setColumns(new ArrayList<>(columns));
        result.setRows(new ArrayList<>(rows));
        return result;
    }

    public static EvaluationReferenceResult failure(String errorCode) {
        EvaluationReferenceResult result = new EvaluationReferenceResult();
        result.setStatus(ERROR);
        result.setFailureSource(BASELINE_SOURCE);
        result.setErrorCode(errorCode);
        result.setBaselineError(true);
        return result;
    }
}
