package com.commerce.dataagent.domain.rule.media;

/** 图片上传与关联的规则上限，由配置提供，业务校验不读取外部存储。 */
public record MediaLimits(long maxBytes, int maxDimension, long maxPixels, int maxPerProduct) {
}
