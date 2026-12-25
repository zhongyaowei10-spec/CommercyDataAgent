package com.commerce.dataagent.mapper;

import com.commerce.dataagent.domain.dto.RefundStatus;
import com.commerce.dataagent.domain.po.RefundPO;
import com.commerce.dataagent.domain.entity.Shipment;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface FulfillmentMapper {

    @Insert("""
            INSERT INTO order_shipments (order_id, carrier, tracking_number, shipped_by)
            SELECT #{id}, #{carrier}, #{tracking}, id FROM accounts
            WHERE username = #{operator} AND account_role IN ('OPERATOR', 'ADMIN')
            """)
    int ship(@Param("id") long id, @Param("carrier") String carrier, @Param("tracking") String tracking,
             @Param("operator") String operator);

    @Update("UPDATE order_shipments SET received_at=#{time} WHERE order_id=#{id}")
    void receive(@Param("id") long id,@Param("time") java.time.Instant time);

    @Select("""
            SELECT carrier, tracking_number, shipped_at FROM order_shipments WHERE order_id = #{id}
            """)
    Shipment shipment(@Param("id") long id);

    @Insert("""
            INSERT INTO order_refunds (order_id, reason, refund_status,requested_amount,reason_code) SELECT id,#{reason},'REQUESTED',total_amount,'OTHER' FROM orders WHERE id=#{id}
            """)
    void requestRefund(@Param("id") long id, @Param("reason") String reason);

    @Update("""
            UPDATE order_refunds r
            SET refund_status = #{next}, reviewed_by = a.id,
                review_reason = #{reason}, reviewed_at = CURRENT_TIMESTAMP(6)
            FROM accounts a
            WHERE a.username = #{operator} AND r.id = #{refundId} AND r.order_id = #{id} AND r.refund_status = 'REQUESTED'
                AND a.account_role IN ('OPERATOR', 'ADMIN')
            """)
    int reviewRefund(@Param("id") long id, @Param("refundId") long refundId, @Param("next") RefundStatus next,
                     @Param("reason") String reason, @Param("operator") String operator);

    @Update("""
            UPDATE order_refunds SET refund_status = 'REFUNDED',completed_at=CURRENT_TIMESTAMP(6),updated_at=CURRENT_TIMESTAMP(6) WHERE order_id = #{id} AND refund_status = 'APPROVED'
            """)
    int completeRefund(@Param("id") long id);

    @Select("""
            SELECT r.id, r.reason, r.refund_status, r.requested_at, a.username, r.review_reason, r.reviewed_at,
                   e.occurred_at AS refunded_at, e.amount AS refunded_amount
            FROM order_refunds r
            LEFT JOIN accounts a ON a.id = r.reviewed_by AND #{includeReviewer} = TRUE
            LEFT JOIN order_events e ON e.order_id = r.order_id AND e.event_type = 'REFUND'
                AND r.refund_status = 'REFUNDED'
            WHERE r.order_id = #{id} ORDER BY r.id DESC
            """)
    List<RefundPO> refunds(@Param("id") long id, @Param("includeReviewer") boolean includeReviewer);
}
