package com.commerce.dataagent.domain.dto.media;

import java.util.List;

/** 商品图片整体提交载荷，revision 用于拒绝过期编辑覆盖。 */
public record MediaSaveRequest(int revision, List<MediaSelection> items) {
}
