package com.commerce.dataagent.mapper;

import com.commerce.dataagent.domain.vo.PaymentAttemptVO;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.*;

@Mapper
public interface FundsAttemptMapper {
    @Select("SELECT amount,status FROM payment_attempts WHERE order_id=#{id} AND idempotency_key=#{key}")
    Map<String,Object> payment(@Param("id") long id,@Param("key") String key);
    @Select("SELECT amount,status FROM refund_attempts WHERE order_id=#{id} AND idempotency_key=#{key}")
    Map<String,Object> refund(@Param("id") long id,@Param("key") String key);
    @Insert("""
        INSERT INTO payment_attempts(order_id,attempt_no,idempotency_key,amount,status,failure_code,requested_at,completed_at)
        SELECT #{id},COALESCE(MAX(attempt_no),0)+1,#{key},#{amount},#{status},#{failure},#{time},#{time}
        FROM payment_attempts WHERE order_id=#{id}
        """)
    void addPayment(@Param("id") long id,@Param("key") String key,@Param("amount") BigDecimal amount,
                    @Param("status") String status,@Param("failure") String failure,@Param("time") Instant time);
    @Select("SELECT id,requested_amount,refund_status FROM order_refunds WHERE order_id=#{id} AND refund_status IN ('APPROVED','FAILED') FOR UPDATE")
    Map<String,Object> activeRefund(long id);
    @Insert("""
        INSERT INTO refund_attempts(refund_id,order_id,attempt_no,idempotency_key,amount,status,failure_code,requested_at,completed_at)
        SELECT #{refund},#{id},COALESCE(MAX(attempt_no),0)+1,#{key},#{amount},#{status},#{failure},#{time},#{time}
        FROM refund_attempts WHERE refund_id=#{refund}
        """)
    void addRefund(@Param("refund") long refund,@Param("id") long id,@Param("key") String key,@Param("amount") BigDecimal amount,
                   @Param("status") String status,@Param("failure") String failure,@Param("time") Instant time);
    @Update("UPDATE order_refunds SET refund_status=#{status},completed_at=#{completed},updated_at=#{time} WHERE id=#{id} AND refund_status IN ('APPROVED','FAILED')")
    int refundStatus(@Param("id") long id,@Param("status") String status,@Param("completed") Instant completed,@Param("time") Instant time);
    @Insert("INSERT INTO order_events(order_id,event_type,amount,occurred_at) VALUES(#{id},#{type},#{amount},#{time})")
    void event(@Param("id") long id,@Param("type") String type,@Param("amount") BigDecimal amount,@Param("time") Instant time);
    @Select("SELECT amount FROM order_events WHERE order_id=#{id} AND event_type='PAYMENT'")
    BigDecimal paidAmount(long id);

    @ConstructorArgs({
            @Arg(column = "attempt_no", javaType = int.class),
            @Arg(column = "amount", javaType = BigDecimal.class),
            @Arg(column = "status", javaType = String.class),
            @Arg(column = "failure_code", javaType = String.class),
            @Arg(column = "requested_at", javaType = Instant.class)
    })
    @Select("SELECT attempt_no, amount, status, failure_code, requested_at FROM payment_attempts "
            + "WHERE order_id = #{id} ORDER BY attempt_no")
    List<PaymentAttemptVO> listPaymentAttempts(long id);
}
