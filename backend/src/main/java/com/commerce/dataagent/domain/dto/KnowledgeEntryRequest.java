package com.commerce.dataagent.domain.dto;

import lombok.Getter;
import lombok.Setter;

/** 知识条目修改请求，携带草稿修订号以防止覆盖并发修改。 */
@Getter
@Setter
public class KnowledgeEntryRequest {
    /** 草稿修订号，更新或构建时用于检测并发修改。 */
    private long revision;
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
    /** 问法示例的预期意图，用于候选发布前的代表性验证。 */
    private String expectedIntent;
    /** 是否将该条目纳入候选知识快照。 */
    private boolean enabled = true;
}
