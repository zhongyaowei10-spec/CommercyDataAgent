package com.commerce.dataagent.domain.vo.media;

/** 商品图片展示项，前端通过 url 访问，不接收 objectKey。 */
public record MediaItemVO(long assetId, String url, String format, int width, int height,
                          int position, boolean primary) {
}
