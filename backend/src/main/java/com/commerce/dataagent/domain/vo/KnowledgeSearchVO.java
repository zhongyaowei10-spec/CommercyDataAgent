package com.commerce.dataagent.domain.vo;

import lombok.Getter;
import lombok.Setter;

/** 候选知识命中结果，保留发布版本和相似度以供检索校验。 */
@Getter
@Setter
public class KnowledgeSearchVO {
    private String entryId;
    private String knowledgeType;
    private String title;
    private String body;
    private String targetId;
    private String version;
    private Double score;
}
