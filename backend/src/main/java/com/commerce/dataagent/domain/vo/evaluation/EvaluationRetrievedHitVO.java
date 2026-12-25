package com.commerce.dataagent.domain.vo.evaluation;

import lombok.Data;

/** 检索命中及其过滤结论，正文不进入汇总列表。 */
@Data
public class EvaluationRetrievedHitVO {
    private int rank;
    private String entryId;
    private String version;
    private Double score;
    private Double distance;
    private String spaceId;
    private String reason;
    private String knowledgeType;
    private String title;
    private String targetId;
}
