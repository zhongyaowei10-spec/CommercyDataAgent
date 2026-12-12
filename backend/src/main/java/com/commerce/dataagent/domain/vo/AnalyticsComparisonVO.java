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
    /** 本次计算固定使用的指标规则版本。 */
    private String ruleVersion;
    /** 用于同期对照的上周区间，UTC 半开区间。 */
    private AnalyticsRange range;
    /** 上周同期区间使用同版规则计算的指标值。 */
    private Map<String, BigDecimal> previousMetrics;
    /** 本期实付金额减上周同期实付金额，人民币元。 */
    private BigDecimal paidDifference;
    /** 百分比数值；分母为零等不可计算场景返回 null。 */
    private BigDecimal paidChangePercent;
    /** 无法计算变化百分比时展示的原因。 */
    private String percentageMessage;
}
