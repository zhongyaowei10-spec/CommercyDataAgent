package com.commerce.dataagent.domain.dto.agent;

import lombok.Getter;
import lombok.Setter;

/** 模型提供的候选及显式覆盖项，必须经 Java 规则与目录校验后才能执行。 */
@Getter
@Setter
public class AgentIntentCandidate {
    private String categoryName;
    private String skuName;
    private String intent;
    private String metric;
    private String period;
    private java.time.LocalDate startDate;
    private java.time.LocalDate endDate;
    private java.time.Instant rangeStart;
    private java.time.Instant rangeEnd;
    private Long skuId;
    private Long categoryId;
    /** null 表示本轮未明确指定比较意图，false 表示明确不比较。 */
    private Boolean compare;
    private String groupBy;
    /** 仅显式确认的覆盖项才可替换会话中已有条件。 */
    private java.util.List<String> overrides = new java.util.ArrayList<>();
}
