package com.commerce.dataagent.domain.po.business;

import lombok.Data;

/** 加锁读取的库存余额。 */
@Data
public class InventoryPO {
    private long id;
    private int stockQuantity;
    private int reservedQuantity;
    private long inventoryVersion;
}
