package com.commerce.dataagent.domain.dto.media;

/** 保存商品时提交的图片选择，position 从 0 开始且同一商品内唯一。 */
public record MediaSelection(long assetId, int position, boolean primary) {
}
