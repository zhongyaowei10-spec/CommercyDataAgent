package com.commerce.dataagent.domain.dto.evaluation;
import lombok.Data;

/** 原始排序与过滤结论，正文只来自同版授权条目。 */
@Data
public class EvaluationRetrievedHit {
    private int rank;
    private String entryId;
    private String version;
    private Double score;
    private Double distance;
    private String spaceId;
    private String reason;
    private String knowledgeType;
    private String title;
    private String body;
    private String targetId;
}
