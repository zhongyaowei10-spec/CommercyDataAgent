package com.commerce.dataagent.domain.vo.agent;

import lombok.Getter;
import lombok.Setter;

/** 本轮确认或待补的问数条件，时间按 UTC 半开区间返回。 */
@Getter
@Setter
public class AgentConditionsVO {
    private String metric;
    private java.time.Instant rangeStart;
    private java.time.Instant rangeEnd;
    private Long skuId;
    private Long categoryId;
    private boolean compare;
    private String groupBy;
}
