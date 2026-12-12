package com.commerce.dataagent.domain.dto.business;

import java.math.BigDecimal;
import lombok.Data;

/** 商品维护请求；库存只能通过独立调整操作修改。 */
@Data
public class CatalogRequest {
    private String code;
    private String name;
    private String description = "";
    private Long categoryId;
    private Long productId;
    private String specification = "";
    private String status = "ACTIVE";
    private BigDecimal unitPrice;
}
