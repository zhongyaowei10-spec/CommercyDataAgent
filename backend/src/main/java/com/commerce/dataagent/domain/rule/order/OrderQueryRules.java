package com.commerce.dataagent.domain.rule.order;

import com.commerce.dataagent.domain.dto.OrderStatus;
import com.commerce.dataagent.domain.dto.order.OrderQuery;
import java.time.Instant;

/** 订单分页与组合筛选参数规则。 */
public final class OrderQueryRules {

    private OrderQueryRules() {
    }

    public static OrderQuery owned(String username, String status, Instant from, Instant to,
                                   int offset, int limit) {
        return build(null, trim(username), status, from, to, offset, limit);
    }

    public static OrderQuery managed(String orderNumber, String username, String status, Instant from, Instant to,
                                     int offset, int limit) {
        return build(trim(orderNumber), trim(username), status, from, to, offset, limit);
    }

    private static OrderQuery build(String orderNumber, String username, String status, Instant from, Instant to,
                                    int offset, int limit) {
        if (offset < 0 || limit < 1 || limit > 100) {
            throw new IllegalArgumentException("分页参数无效：offset 须非负，limit 为 1 至 100。");
        }
        if (status != null && !status.isBlank()) {
            try {
                OrderStatus.valueOf(status);
            } catch (IllegalArgumentException invalid) {
                throw new IllegalArgumentException("订单状态参数无效。");
            }
        }
        if (orderNumber != null && orderNumber.length() > 50) {
            throw new IllegalArgumentException("订单号最多 50 个字符。");
        }
        if (username != null && username.length() > 60) {
            throw new IllegalArgumentException("顾客账号最多 60 个字符。");
        }
        if (from != null && to != null && !from.isBefore(to)) {
            throw new IllegalArgumentException("下单时间范围无效。");
        }
        return new OrderQuery(orderNumber, username, blankToNull(status), from, to, offset, limit);
    }

    private static String trim(String text) {
        return text == null ? null : text.strip();
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }
}
