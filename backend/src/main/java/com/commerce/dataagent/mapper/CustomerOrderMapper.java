package com.commerce.dataagent.mapper;

import com.commerce.dataagent.domain.dto.AddressDTO;
import com.commerce.dataagent.domain.po.OrderItemPO;
import com.commerce.dataagent.domain.entity.Order;
import com.commerce.dataagent.domain.po.OrderSummaryPO;
import com.commerce.dataagent.domain.po.SkuPO;
import java.math.BigDecimal;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface CustomerOrderMapper {

    String OWNED_ORDER = """
            FROM orders o JOIN accounts a ON a.id = o.customer_id
            WHERE a.username = #{username}
            """;

    String ORDER_DETAIL = """
            SELECT o.id, o.order_number, o.order_status, o.total_amount, o.created_at,
                   o.recipient, o.phone, o.street
            """;

    String SUMMARY = "SELECT o.order_number, o.order_status, o.total_amount, o.created_at ";

    @Select(SUMMARY + OWNED_ORDER + " ORDER BY o.id DESC")
    List<OrderSummaryPO> listOwned(@Param("username") String username);

    @Select(SUMMARY + "FROM orders o ORDER BY o.id DESC")
    List<OrderSummaryPO> listManaged();

    @Select(ORDER_DETAIL + " FROM orders o WHERE o.order_number = #{number}")
    Order findManaged(@Param("number") String number);

    @Select(ORDER_DETAIL + " FROM orders o WHERE o.order_number = #{number} FOR UPDATE")
    Order lockManaged(@Param("number") String number);

    @Select(ORDER_DETAIL + OWNED_ORDER + " AND o.order_number = #{number}")
    Order findOwned(@Param("number") String number, @Param("username") String username);

    @Select(ORDER_DETAIL + OWNED_ORDER + " AND o.order_number = #{number} FOR UPDATE OF o")
    Order lockOwned(@Param("number") String number, @Param("username") String username);

    @Select("""
            SELECT sku_id, sku_code, product_name, category_id, category_name, unit_price, quantity,
                   unit_price * quantity AS line_amount
            FROM order_items WHERE order_id = #{orderId} ORDER BY sku_id
            """)
    List<OrderItemPO> items(@Param("orderId") long orderId);

    @Insert("""
            INSERT INTO orders (order_number, customer_id, order_status, total_amount, created_at, recipient, phone, street, payment_expires_at)
            SELECT #{number}, id, 'PENDING_PAYMENT', #{total}, CURRENT_TIMESTAMP(6),
                   #{address.recipient}, #{address.phone}, #{address.street}, TIMESTAMPADD(MINUTE,30,CURRENT_TIMESTAMP(6))
            FROM accounts WHERE username = #{username} AND account_role = 'CUSTOMER'
            """)
    int create(@Param("number") String number, @Param("username") String username,
               @Param("total") BigDecimal total, @Param("address") AddressDTO address);

    @Insert("""
            INSERT INTO order_items (order_id, sku_id, sku_code, product_name, category_id, category_name,
                                     unit_price, quantity, product_id, product_code, specification)
            SELECT #{orderId}, #{sku.skuId}, #{sku.skuCode}, #{sku.name}, #{sku.categoryId}, #{sku.categoryName},
                    #{sku.unitPrice}, #{quantity},p.id,p.product_code,s.specification
            FROM skus s JOIN products p ON p.id=s.product_id WHERE s.id=#{sku.skuId}
            """)
    void addItem(@Param("orderId") long orderId, @Param("sku") SkuPO sku,
                 @Param("quantity") int quantity);
}
