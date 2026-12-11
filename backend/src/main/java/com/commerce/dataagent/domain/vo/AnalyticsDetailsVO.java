package com.commerce.dataagent.domain.vo;

import java.util.List;
import com.commerce.dataagent.domain.dto.AnalyticsRange;

public class AnalyticsDetailsVO {
    private String ruleVersion;
    private AnalyticsRange range;
    private List<AnalyticsDetailVO> items;
    private int limit;
    private int offset;
    private boolean hasMore;

    public String getRuleVersion() {
        return ruleVersion;
    }

    public void setRuleVersion(String ruleVersion) {
        this.ruleVersion = ruleVersion;
    }

    public AnalyticsRange getRange() {
        return range;
    }

    public void setRange(AnalyticsRange range) {
        this.range = range;
    }

    public List<AnalyticsDetailVO> getItems() {
        return items;
    }

    public void setItems(List<AnalyticsDetailVO> items) {
        this.items = items;
    }

    public int getLimit() {
        return limit;
    }

    public void setLimit(int limit) {
        this.limit = limit;
    }

    public int getOffset() {
        return offset;
    }

    public void setOffset(int offset) {
        this.offset = offset;
    }

    public boolean getHasMore() {
        return hasMore;
    }

    public void setHasMore(boolean hasMore) {
        this.hasMore = hasMore;
    }
}
