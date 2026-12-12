package com.commerce.dataagent.domain.vo;

import com.commerce.dataagent.domain.dto.AnalyticsRange;
import java.util.List;
import lombok.Getter;
import lombok.Setter;

/** 经营明细分页结果，固定版本和区间以保持下钻口径一致。 */
@Getter
@Setter
public class AnalyticsDetailsVO {
    private String ruleVersion;
    private AnalyticsRange range;
    private List<AnalyticsDetailVO> items;
    private int limit;
    private int offset;
    private boolean hasMore;
}
