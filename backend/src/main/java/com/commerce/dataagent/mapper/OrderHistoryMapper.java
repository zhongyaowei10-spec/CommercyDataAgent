package com.commerce.dataagent.mapper;

import com.commerce.dataagent.domain.dto.OrderStatus;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface OrderHistoryMapper {
    @Insert("""
        INSERT INTO order_status_history(order_id,sequence_no,from_status,to_status,event_kind,reason_code,
          actor_id,actor_type,occurred_at,idempotency_key)
        SELECT #{id},COALESCE(MAX(sequence_no),0)+1,#{prior},#{next},#{kind},#{reason},
          (SELECT id FROM accounts WHERE username=#{actor}),
          COALESCE((SELECT account_role FROM accounts WHERE username=#{actor}),'SYSTEM'),#{time},#{key}
        FROM order_status_history WHERE order_id=#{id}
        """)
    void add(@Param("id") long id, @Param("prior") OrderStatus prior, @Param("next") OrderStatus next,
             @Param("kind") String kind, @Param("reason") String reason, @Param("actor") String actor,
             @Param("time") Instant time, @Param("key") String key);

    @Update("""
        UPDATE orders SET order_status=#{next},updated_at=#{time},
          paid_at=CASE WHEN #{prior}='PENDING_PAYMENT' AND #{next}='PENDING_SHIPMENT' THEN #{time} ELSE paid_at END,
          closed_at=CASE WHEN #{next}='CLOSED' THEN #{time} ELSE closed_at END,
          close_reason=CASE WHEN #{next}='CLOSED' THEN #{reason} ELSE close_reason END,
          received_at=CASE WHEN #{next}='COMPLETED' THEN #{time} ELSE received_at END
        WHERE id=#{id} AND order_status=#{prior}
        """)
    int transition(@Param("id") long id, @Param("prior") OrderStatus prior, @Param("next") OrderStatus next,
                   @Param("reason") String reason, @Param("time") Instant time);
    @Select("SELECT payment_expires_at FROM orders WHERE id=#{id}") Instant expiry(long id);
    @Select("SELECT order_number FROM orders WHERE order_status='PENDING_PAYMENT' AND payment_expires_at<=#{now} ORDER BY payment_expires_at,id LIMIT 100")
    List<String> expired(Instant now);
}
