-- 先核对成功支付的明细，不能用修正金额掩盖既有不一致。
CREATE TEMPORARY TABLE business_integrity_guard (
    invalid_count BIGINT NOT NULL COMMENT '不一致记录数',
    CHECK(invalid_count=0)
) COMMENT='成交明细迁移校验';
INSERT INTO business_integrity_guard
SELECT COUNT(*) FROM order_events e WHERE e.event_type='PAYMENT'
 AND e.amount<>COALESCE((SELECT SUM(i.unit_price*i.quantity) FROM order_items i WHERE i.order_id=e.order_id),-1);
ALTER TABLE inventory_movements
    ADD COLUMN opening_sku_id BIGINT GENERATED ALWAYS AS (CASE WHEN movement_type='OPENING' THEN sku_id END) VIRTUAL COMMENT '期初库存唯一规格',
    ADD UNIQUE(opening_sku_id),
    ADD CHECK(sequence_no>0),
    ADD CHECK(
      (movement_type='OPENING' AND stock_before=0 AND reserved_before=0 AND sequence_no=1)
      OR (movement_type='RESERVE' AND stock_delta=0 AND reserved_delta>0)
      OR (movement_type='RELEASE' AND stock_delta=0 AND reserved_delta<0)
      OR (movement_type='PAYMENT_DEDUCT' AND stock_delta<0 AND reserved_delta=stock_delta)
      OR (movement_type='REFUND_RESTORE' AND stock_delta>0 AND reserved_delta=0)
      OR (movement_type='MANUAL_ADJUST' AND stock_delta<>0 AND reserved_delta=0)
    );
DROP TEMPORARY TABLE business_integrity_guard;
