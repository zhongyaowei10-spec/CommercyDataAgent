package com.commerce.dataagent.domain.vo.checkout;

import java.math.BigDecimal;

/** 预览冻结的单项条目。 */
public record PreviewItemVO(long cartItemId, long skuId, String name, String specification,
                            int quantity, BigDecimal unitPrice, BigDecimal lineAmount, int itemRevision) {
}
