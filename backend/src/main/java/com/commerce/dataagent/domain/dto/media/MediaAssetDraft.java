package com.commerce.dataagent.domain.dto.media;

/** 上传落库载荷；objectKey 由服务端生成，状态由服务层控制。 */
public record MediaAssetDraft(String objectKey, String format, long byteSize, int width, int height,
                              String sha256, String status, long uploadedBy) {
}
