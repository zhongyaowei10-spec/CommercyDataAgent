package com.commerce.dataagent.domain.vo.media;

import java.util.List;

/** 商品图片集合与当前修订号，保存时用于并发冲突保护。 */
public record ProductMediaVO(long productId, int revision, List<MediaItemVO> items) {
}
