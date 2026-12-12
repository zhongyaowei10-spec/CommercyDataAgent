package com.commerce.dataagent.domain.vo.agent;

import lombok.Getter;
import lombok.Setter;

/** 问数使用的知识证据，保留来源及版本以供结果追溯。 */
@Getter
@Setter
public class AgentEvidenceVO {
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
    /** 证据来源标识，区分精确别名、向量召回和发布快照等。 */
    private String source;
}
