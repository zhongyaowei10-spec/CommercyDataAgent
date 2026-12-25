package com.commerce.dataagent.domain.entity;

import java.time.Instant;

/**
 * 顾客地址簿的持久化实体。订单只保存下单时的地址快照，不关联本记录。
 *
 * @param id 地址数据库主键。
 * @param ownerId 地址所属顾客账号标识。
 * @param recipient 收货人姓名。
 * @param phone 收货联系电话。
 * @param street 详细收货地址。
 * @param isDefault 是否为该顾客的默认地址。
 * @param revision 地址修订号，每次编辑递增。
 * @param createdAt 创建 UTC 时刻。
 * @param updatedAt 最近更新 UTC 时刻。
 */
public record CustomerAddress(long id, long ownerId, String recipient, String phone, String street,
                              boolean isDefault, int revision, Instant createdAt, Instant updatedAt) {
}
