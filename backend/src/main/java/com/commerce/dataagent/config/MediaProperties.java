package com.commerce.dataagent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 本地图片存储目录与上传上限，由环境变量覆盖。 */
@ConfigurationProperties(prefix = "commerce.media")
public record MediaProperties(String directory, long maxBytes, int maxDimension, long maxPixels, int maxPerProduct) {
}
