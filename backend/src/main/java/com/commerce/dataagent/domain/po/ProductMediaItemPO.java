package com.commerce.dataagent.domain.po;

/** 商品图片关联投影，含生成访问地址所需的资产事实。 */
public record ProductMediaItemPO(long assetId, String objectKey, String format, int width, int height,
                                 int position, boolean primary) {
}
