package com.commerce.dataagent.domain.vo.media;

/** 上传结果，仅暴露稳定图片标识与访问地址，不暴露宿主机路径。 */
public record MediaAssetVO(long id, String url, String format, int width, int height,
                           long byteSize, String status) {
}
