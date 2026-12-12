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
    /** 按指标标识返回的不可计算原因或口径提示。 */
    private Map<String, String> metricMessages;

    /** 本次计算固定使用的指标规则版本。 */
    private String ruleVersion;
    /** 本次计算实际采用的 UTC 半开时间区间。 */
    private AnalyticsRange range;
    /** 按指标标识返回数值；金额单位为元，无法计算的值为 null。 */
    private Map<String, BigDecimal> metrics;
    /** 同版规则下的上周同期比较结果，未启用比较时为空。 */
    private AnalyticsComparisonVO comparison;
    /** 按业务日期分组的指标趋势。 */
    private List<AnalyticsBucketVO> trend;
    /** 按成交主分类分组的指标排行。 */
    private List<AnalyticsBucketVO> categoryRanking;
    /** 按成交 SKU 分组的指标排行。 */
    private List<AnalyticsBucketVO> productRanking;
    /** 本次看板查询完成时记录的业务 UTC 时刻。 */
    private Instant queriedAt;
    /** 结果涉及的成功事件中最近的发生时刻，无数据时可为空。 */
    private Instant dataUpdatedAt;
    /** 当前待发货订单数量，与所选统计区间的成交额分开呈现。 */
    private long pendingShipment;
    /** 当前待处理退款数量，与成功退款金额分开呈现。 */
    private long pendingRefund;
}
