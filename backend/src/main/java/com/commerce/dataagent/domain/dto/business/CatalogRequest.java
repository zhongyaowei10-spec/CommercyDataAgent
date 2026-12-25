package com.commerce.dataagent.domain.dto.business;

import java.math.BigDecimal;
import lombok.Data;

/** 商品维护请求；库存只能通过独立调整操作修改。 */
@Data
public class CatalogRequest {
    /** 新增分类、商品或 SKU 使用的业务编码。 */
    private String code;
    /** 面向业务用户展示的名称。 */
    private String name;
    /** 商品详情或目录对象的业务描述。 */
    private String description = "";
    /** 商品当前主分类标识。 */
    private Long categoryId;
    /** 所属商品主档的标识。 */
    private Long productId;
    /** SKU 的规格说明，如颜色、尺寸或容量。 */
    private String specification = "";
    /** 分类或商品的启停状态，取 ACTIVE 或 INACTIVE。 */
    private String status = "ACTIVE";
    /** 单件售价，人民币元，保留两位小数。 */
    private BigDecimal unitPrice;
    /** 分类展示顺序，数值越小越靠前。 */
    private Integer sortOrder = 0;
}
