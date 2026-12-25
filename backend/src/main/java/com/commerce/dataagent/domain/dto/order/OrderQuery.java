package com.commerce.dataagent.domain.dto.order;

import java.time.Instant;

/** 订单分页筛选条件，时间边界为 UTC 左闭右开。 */
public record OrderQuery(String orderNumber, String username, String status, Instant from, Instant to,
                         int offset, int limit) {
}
