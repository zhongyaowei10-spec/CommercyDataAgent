package com.commerce.dataagent.mapper;

import org.apache.ibatis.annotations.*;

/** 专用于隔离库的确定性经营样本，所有测试 SQL 同样走 MyBatis。 */
@Mapper
public interface AgentFixtureMapper {
    @Insert("""
        INSERT INTO orders(order_number,customer_id,order_status,total_amount,created_at)
        VALUES(#{number},1,'PENDING_SHIPMENT',318,'2026-12-08 15:55:00')
        """)
    void order(@Param("number") String number);
    @Insert("""
        INSERT INTO order_items(order_id,sku_id,sku_code,product_name,category_id,category_name,unit_price,quantity,product_id,product_code)
        SELECT id,1,'HOME-01','棉麻收纳篮',1,'家居',129,2,(SELECT product_id FROM skus WHERE id=1),(SELECT p.product_code FROM products p JOIN skus s ON s.product_id=p.id WHERE s.id=1) FROM orders WHERE order_number=#{number}
        UNION ALL
        SELECT id,2,'DIGITAL-01','桌面充电线',2,'数码',60,1,(SELECT product_id FROM skus WHERE id=2),(SELECT p.product_code FROM products p JOIN skus s ON s.product_id=p.id WHERE s.id=2) FROM orders WHERE order_number=#{number}
        """)
    void items(@Param("number") String number);
    @Insert("""
        INSERT INTO order_events(order_id,event_type,amount,occurred_at)
        SELECT id,'PAYMENT',318,'2026-12-08 16:05:00' FROM orders WHERE order_number=#{number}
        """)
    void payment(@Param("number") String number);
    @Delete("DELETE FROM orders WHERE order_number=#{number}")
    void remove(@Param("number") String number);
}
