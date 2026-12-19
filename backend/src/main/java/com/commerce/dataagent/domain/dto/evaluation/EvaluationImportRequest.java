package com.commerce.dataagent.domain.dto.evaluation;

import java.util.List;
import lombok.Data;

/** 导入需要携带预检时的草稿摘要，防止覆盖其他管理员的修改。 */
@Data
public class EvaluationImportRequest {
    private String expectedHash;
    private List<EvaluationCaseRequest> cases;
}
