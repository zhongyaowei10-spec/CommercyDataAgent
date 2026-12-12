package com.commerce.dataagent.domain.dto.business;

import lombok.Data;

@Data
public class StockAdjustment {
    /** 手工库存调整件数；正数增加、负数减少，不得为零。 */
    private int quantity;
    /** 库存调整原因分类，如补货、盘点、损耗或其他。 */
    private String reason;
    /** 操作备注，用于人工追溯，不作为问数开放字段。 */
    private String remark;
    /** 本次调整的幂等键；相同键只允许重放相同调整载荷。 */
    private String key;
}
