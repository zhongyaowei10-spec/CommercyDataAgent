package com.commerce.dataagent.domain.vo;

import com.commerce.dataagent.domain.dto.AnalyticsRange;
import java.math.BigDecimal;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;

/** 固定规则版本下的同期比较结果，百分比无法计算时返回原因。 */
@Getter
@Setter
public class AnalyticsComparisonVO {
    private String ruleVersion;
    private AnalyticsRange range;
    private Map<String, BigDecimal> previousMetrics;
    private BigDecimal paidDifference;
    /** 百分比数值；分母为零等不可计算场景返回 null。 */
    private BigDecimal paidChangePercent;
    private String percentageMessage;
}
