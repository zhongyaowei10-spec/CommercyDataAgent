package com.commerce.dataagent.domain.vo.checkout;

import java.math.BigDecimal;

/** 变价提示：上次确认价与当前价并列，不能静默按任一价格成交。 */
public record PriceChangeVO(long cartItemId, long skuId, String name,
                            BigDecimal confirmedUnitPrice, BigDecimal currentUnitPrice) {
}
