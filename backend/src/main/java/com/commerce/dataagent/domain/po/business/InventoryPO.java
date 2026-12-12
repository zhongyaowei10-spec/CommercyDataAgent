package com.commerce.dataagent.domain.po.business;

import lombok.Data;

/** 加锁读取的库存余额。 */
@Data
public class InventoryPO {
    /** 被锁定或查询的 SKU 数据库标识。 */
    private long id;
    /** 当前账面库存件数，包含已被订单预占的部分。 */
    private int stockQuantity;
    /** 当前待支付订单预占的件数，可售库存为账面库存减预占。 */
    private int reservedQuantity;
    /** 该 SKU 最新库存流水序号，用于余额与有序流水同步。 */
    private long inventoryVersion;
}
