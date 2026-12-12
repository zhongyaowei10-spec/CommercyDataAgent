package com.commerce.dataagent.domain.vo;

import com.commerce.dataagent.domain.dto.AnalyticsRange;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;

/** 同一规则版本与查询区间下的经营指标、排行及数据更新时间。 */
@Getter
@Setter
public class AnalyticsDashboardVO {
    private Map<String, String> metricMessages;

    private String ruleVersion;
    private AnalyticsRange range;
    /** 按指标标识返回数值；金额单位为元，无法计算的值为 null。 */
    private Map<String, BigDecimal> metrics;
    private AnalyticsComparisonVO comparison;
    private List<AnalyticsBucketVO> trend;
    private List<AnalyticsBucketVO> categoryRanking;
    private List<AnalyticsBucketVO> productRanking;
    private Instant queriedAt;
    private Instant dataUpdatedAt;
    private long pendingShipment;
    private long pendingRefund;
}
