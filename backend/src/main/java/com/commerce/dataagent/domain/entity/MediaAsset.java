package com.commerce.dataagent.domain.entity;

import java.time.Instant;

/** 图片资产落库实体，objectKey 只在服务内部使用。 */
public record MediaAsset(long id, String provider, String objectKey, String format, long byteSize,
                         int width, int height, String sha256, String status, long uploadedBy,
                         String failureReason, Instant createdAt, Instant updatedAt,
                         Long productId, Integer position, Instant boundAt) {

    /** 兼容未绑定资产与既有单测的原构造器。 */
    public MediaAsset(long id, String provider, String objectKey, String format, long byteSize,
                      int width, int height, String sha256, String status, long uploadedBy,
                      String failureReason, Instant createdAt, Instant updatedAt) {
        this(id, provider, objectKey, format, byteSize, width, height, sha256, status, uploadedBy,
                failureReason, createdAt, updatedAt, null, null, null);
    }
}
