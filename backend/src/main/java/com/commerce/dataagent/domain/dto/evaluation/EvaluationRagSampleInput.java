package com.commerce.dataagent.domain.dto.evaluation;

import java.util.ArrayList;
import java.util.List;
import lombok.Data;

/**
 * 单题单次检索的指标输入。
 *
 * <p>relevantKnowledgeGroups 为 null 表示未标注，空列表表示人工审核确认无相关知识；
 * requiredKnowledgeGroups 为 null 或空列表表示未设置必需知识组。
 */
@Data
public class EvaluationRagSampleInput {
    /** 请求的 TopK，必须为正整数。 */
    private Integer k;
    /** SUCCESS 或 ERROR；检索依赖失败不得冒充空返回。 */
    private String retrievalStatus = "SUCCESS";
    /** 按有效排名排列的返回条目 ID，可含重复值，由规则保留首次出现并去重。 */
    private List<String> returnedIds = new ArrayList<>();
    /** 标准相关知识等价组；每组内不同 ID 视为同一知识概念。 */
    private List<List<String>> relevantKnowledgeGroups;
    /** 必需知识等价组。 */
    private List<List<String>> requiredKnowledgeGroups;
}
