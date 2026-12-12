package com.commerce.dataagent.domain.vo;

import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

/** 候选构建与生效状态视图，冻结模型身份用于校验索引兼容性。 */
@Getter
@Setter
public class KnowledgeBuildVO {
    private String version;
    private long draftId;
    private long draftRevision;
    private String requestedBy;
    private String status;
    /** 候选冻结的模型身份，模型及维度变化后须重新构建。 */
    private String modelId;
    private int dimensions;
    private String collectionName;
    private int attempts;
    private int indexedCount;
    private String error;
    private Instant createdAt;
    private Instant completedAt;
    private Instant activatedAt;
    private String activatedBy;
    private String activationError;
    // 保留既有 isActive() 契约，其他 boolean 属性沿用 getX 命名。
    @Getter(AccessLevel.NONE)
    private boolean active;

    public boolean isActive() {
        return active;
    }
}
