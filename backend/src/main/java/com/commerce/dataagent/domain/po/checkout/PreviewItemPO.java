package com.commerce.dataagent.domain.po.checkout;

import java.math.BigDecimal;

/** 预览冻结条目投影。 */
public record PreviewItemPO(long cartItemId, long skuId, String name, String specification,
                            int itemRevision, int quantity, BigDecimal unitPrice, BigDecimal lineAmount) {
}
