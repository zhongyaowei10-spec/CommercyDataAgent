package com.commerce.dataagent.domain.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 知识条目的持久化实体，所属草稿或发布版本由调用方指定。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class KnowledgeEntry {
    private String entryId;
    private String knowledgeType;
    private String title;
    private String body;
    private String targetId;
    private String expectedIntent;
    private boolean enabled = true;
}
