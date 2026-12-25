package com.commerce.dataagent.domain.vo;

import lombok.Getter;
import lombok.Setter;

/** 候选知识命中结果，保留发布版本和相似度以供检索校验。 */
@Getter
@Setter
public class KnowledgeSearchVO {
    /** 知识条目的稳定标识，同一条目跨版本沿用。 */
    private String entryId;
    /** 知识类别，区分别名、指标定义、字段定义和问法示例等。 */
    private String knowledgeType;
    /** 知识条目的标题或业务词语。 */
    private String title;
    /** 知识正文，用于解释业务口径或提供检索证据。 */
    private String body;
    /** 知识指向的指标、字段或目录对象标识。 */
    private String targetId;
    /** 对应的知识或指标规则快照版本。 */
    private String version;
    /** 向量检索的相关性得分，不作为权限或口径正确性的判断依据。 */
    private Double score;
    /** 原始余弦距离，score = 1 - distance。 */
    private Double distance;
    /** 不可变检索空间身份。 */
    private String spaceId;
}
