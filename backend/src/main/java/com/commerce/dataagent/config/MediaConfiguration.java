package com.commerce.dataagent.config;

import com.commerce.dataagent.domain.rule.media.MediaLimits;
import com.commerce.dataagent.integration.storage.ImageStorage;
import com.commerce.dataagent.integration.storage.LocalImageStorage;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 图片存储只有本地实现，业务层只依赖 ImageStorage 边界。 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(MediaProperties.class)
class MediaConfiguration {

    @Bean
    MediaLimits mediaLimits(MediaProperties properties) {
        if (properties.directory() == null || properties.directory().isBlank()) {
            throw new IllegalArgumentException("图片存储目录不能为空。");
        }
        if (properties.maxBytes() <= 0 || properties.maxDimension() <= 0
                || properties.maxPixels() <= 0 || properties.maxPerProduct() <= 0) {
            throw new IllegalArgumentException("图片上传上限必须为正数。");
        }
        return new MediaLimits(properties.maxBytes(), properties.maxDimension(),
                properties.maxPixels(), properties.maxPerProduct());
    }

    @Bean
    ImageStorage imageStorage(MediaProperties properties) {
        return new LocalImageStorage(properties.directory());
    }
}
