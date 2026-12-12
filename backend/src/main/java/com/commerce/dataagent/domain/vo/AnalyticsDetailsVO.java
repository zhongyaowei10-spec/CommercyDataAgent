package com.commerce.dataagent.domain.vo;

import com.commerce.dataagent.domain.dto.AnalyticsRange;
import java.util.List;
import lombok.Getter;
import lombok.Setter;

/** 经营明细分页结果，固定版本和区间以保持下钻口径一致。 */
@Getter
@Setter
public class AnalyticsDetailsVO {
    /** 本次计算固定使用的指标规则版本。 */
    private String ruleVersion;
    /** 本次计算实际采用的 UTC 半开时间区间。 */
    private AnalyticsRange range;
    /** 当前页的成功事件成交明细。 */
    private List<AnalyticsDetailVO> items;
    /** 单页最多返回的记录数。 */
    private int limit;
    /** 分页跳过的记录数，从零开始。 */
    private int offset;
    /** 当前页之后是否还有更多明细记录。 */
    private boolean hasMore;
}
