package com.commerce.dataagent.domain.dto.business;

import lombok.Data;

@Data
public class StockAdjustment {
    private int quantity;
    private String reason;
    private String remark;
    private String key;
}
