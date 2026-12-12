package com.commerce.dataagent.domain.po;

import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** 知识候选构建及发布状态的查询投影，包含操作者和冻结模型信息。 */
@Getter
@Setter
public class KnowledgeBuildPO {
    private String version;
    private long draftId;
    private long draftRevision;
    private String requestedBy;
    private String status;
    /** 候选冻结的模型身份，检索前须与当前配置核对。 */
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
}
