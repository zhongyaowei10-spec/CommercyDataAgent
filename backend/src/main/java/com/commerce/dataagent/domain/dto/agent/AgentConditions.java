package com.commerce.dataagent.domain.dto.agent;

import lombok.Getter;
import lombok.Setter;

/** 已确认或待补条件；实际时刻为 UTC 半开区间，缺失字段表示尚未指定。 */
@Getter
@Setter
public class AgentConditions {
    private String metric;
    private java.time.Instant rangeStart;
    private java.time.Instant rangeEnd;
    private Long skuId;
    private Long categoryId;
    private boolean compare;
    private String groupBy;
}
