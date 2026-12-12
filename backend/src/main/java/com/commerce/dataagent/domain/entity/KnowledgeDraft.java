package com.commerce.dataagent.domain.entity;

import java.time.Instant;
import lombok.Data;

/**
 * 知识草稿的持久化实体。
 */
@Data
public class KnowledgeDraft {
    private long id;
    private long ownerId;
    private String sourceVersion;
    private long revision;
    private Instant createdAt;
}
