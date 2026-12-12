package com.commerce.dataagent.domain.vo;

import lombok.Getter;
import lombok.Setter;

/** 知识条目展示视图，停用条目不参与新候选的知识召回。 */
@Getter
@Setter
public class KnowledgeEntryVO {
    private String entryId;
    private String knowledgeType;
    private String title;
    private String body;
    private String targetId;
    private String expectedIntent;
    private boolean enabled = true;
}
