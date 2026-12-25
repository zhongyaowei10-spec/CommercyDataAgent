package com.commerce.dataagent.domain.vo.customer;

import java.time.Instant;

/**
 * 顾客本人地址视图，仅在服务端确认归属后返回。
 *
 * @param id 地址标识。
 * @param recipient 收货人姓名。
 * @param phone 收货联系电话。
 * @param street 详细收货地址。
 * @param isDefault 是否为默认地址。
 * @param revision 地址修订号，编辑与删除时回传。
 * @param createdAt 创建时间。
 * @param updatedAt 更新时间。
 */
public record CustomerAddressVO(long id, String recipient, String phone, String street, boolean isDefault,
                                int revision, Instant createdAt, Instant updatedAt) {
}
