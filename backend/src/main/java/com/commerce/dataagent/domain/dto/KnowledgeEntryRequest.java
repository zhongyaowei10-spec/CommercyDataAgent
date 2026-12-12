package com.commerce.dataagent.domain.dto;

import lombok.Getter;
import lombok.Setter;

/** 知识条目修改请求，携带草稿修订号以防止覆盖并发修改。 */
@Getter
@Setter
public class KnowledgeEntryRequest {
    private long revision;
    private String entryId;
    private String knowledgeType;
    private String title;
    private String body;
    private String targetId;
    private String expectedIntent;
    private boolean enabled = true;
}
