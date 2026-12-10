package com.commerce.dataagent.mapper;

import com.commerce.dataagent.domain.dto.OrderEventType;
import com.commerce.dataagent.domain.dto.OrderStatus;
import java.math.BigDecimal;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface OrderLifecycleMapper {

    @Update("""
            UPDATE orders SET order_status = #{next}
            WHERE id = #{id} AND order_status = #{prior}
            """)
    int changeStatus(@Param("id") long id, @Param("prior") OrderStatus prior, @Param("next") OrderStatus next);

    @Update("""
            UPDATE skus SET stock_quantity = stock_quantity - #{quantity},
                            reserved_quantity = reserved_quantity - #{quantity}
            WHERE id = #{skuId} AND reserved_quantity >= #{quantity}
            """)
    int consumeStock(@Param("skuId") long skuId, @Param("quantity") int quantity);

    @Update("""
            UPDATE skus SET reserved_quantity = reserved_quantity - #{quantity}
            WHERE id = #{skuId} AND reserved_quantity >= #{quantity}
            """)
    int releaseStock(@Param("skuId") long skuId, @Param("quantity") int quantity);

    @Update("UPDATE skus SET stock_quantity = stock_quantity + #{quantity} WHERE id = #{skuId}")
    int restock(@Param("skuId") long skuId, @Param("quantity") int quantity);

    @Select("""
            SELECT EXISTS(SELECT 1 FROM order_events WHERE order_id = #{id} AND event_type = #{type})
            """)
    boolean hasEvent(@Param("id") long id, @Param("type") OrderEventType type);

    @Insert("""
            INSERT INTO order_events (order_id, event_type, amount) VALUES (#{id}, #{type}, #{amount})
            """)
    void addEvent(@Param("id") long id, @Param("type") OrderEventType type, @Param("amount") BigDecimal amount);
}
