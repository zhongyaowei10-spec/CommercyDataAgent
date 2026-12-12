-- 在暂停旧程序写入的维护窗口执行；不编造迁移前的交易与库存历史。
CREATE TEMPORARY TABLE business_migration_guard (
    invalid_count BIGINT NOT NULL COMMENT '不一致记录数',
    CHECK (invalid_count = 0)
) COMMENT='业务迁移一致性校验';
INSERT INTO business_migration_guard
SELECT COUNT(*) FROM skus s LEFT JOIN (
    SELECT i.sku_id, SUM(i.quantity) AS reserved
    FROM order_items i JOIN orders o ON o.id=i.order_id
    WHERE o.order_status='PENDING_PAYMENT' GROUP BY i.sku_id
) r ON r.sku_id=s.id WHERE s.reserved_quantity<>COALESCE(r.reserved,0);
INSERT INTO business_migration_guard
SELECT COUNT(*) FROM order_events e JOIN orders o ON o.id=e.order_id WHERE e.amount<>o.total_amount;

ALTER TABLE categories
    ADD COLUMN category_code VARCHAR(40) NULL COMMENT '分类编码',
    ADD COLUMN active BOOLEAN NOT NULL DEFAULT TRUE COMMENT '是否启用',
    ADD COLUMN created_at TIMESTAMP(6) NULL COMMENT '创建时间，历史未知为空',
    ADD COLUMN updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间';
UPDATE categories SET category_code=CONCAT('CAT-',id);
ALTER TABLE categories MODIFY category_code VARCHAR(40) NOT NULL COMMENT '分类编码', ADD UNIQUE(category_code);

CREATE TABLE products (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY COMMENT '商品标识',
    product_code VARCHAR(40) NOT NULL UNIQUE COMMENT '商品编码',
    name VARCHAR(120) NOT NULL COMMENT '商品名称',
    description VARCHAR(2000) NOT NULL DEFAULT '' COMMENT '商品描述',
    image_url VARCHAR(500) NULL COMMENT '商品图片地址',
    category_id BIGINT NOT NULL COMMENT '当前主分类',
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' COMMENT '在售状态',
    created_at TIMESTAMP(6) NULL COMMENT '创建时间，历史未知为空',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间',
    FOREIGN KEY(category_id) REFERENCES categories(id),
    CHECK(status IN ('ACTIVE','INACTIVE')),
    INDEX ix_product_category(category_id,status,id)
) ENGINE=InnoDB COMMENT='商品主档';
INSERT INTO products(product_code,name,category_id) SELECT CONCAT('PRODUCT-',id),name,category_id FROM skus;

ALTER TABLE skus
    ADD COLUMN product_id BIGINT NULL COMMENT '所属商品',
    ADD COLUMN specification VARCHAR(300) NOT NULL DEFAULT '' COMMENT '规格说明',
    ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' COMMENT '在售状态',
    ADD COLUMN created_at TIMESTAMP(6) NULL COMMENT '创建时间，历史未知为空',
    ADD COLUMN updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间',
    ADD COLUMN inventory_version BIGINT NOT NULL DEFAULT 0 COMMENT '库存流水序号',
    ADD COLUMN inventory_opened_at TIMESTAMP(6) NULL COMMENT '库存历史起点';
UPDATE skus s JOIN products p ON p.product_code=CONCAT('PRODUCT-',s.id) SET s.product_id=p.id;
ALTER TABLE skus
    MODIFY product_id BIGINT NOT NULL COMMENT '所属商品',
    ADD FOREIGN KEY(product_id) REFERENCES products(id),
    ADD CHECK(status IN ('ACTIVE','INACTIVE')),
    ADD INDEX ix_sku_product(product_id,status,id);

CREATE TABLE customer_profiles (
    customer_id BIGINT NOT NULL PRIMARY KEY COMMENT '顾客账号标识',
    customer_code VARCHAR(40) NOT NULL UNIQUE COMMENT '经营分析客户编码',
    registered_at TIMESTAMP(6) NULL COMMENT '注册时间，历史未知为空',
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '资料记录时间',
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间',
    FOREIGN KEY(customer_id) REFERENCES accounts(id)
) ENGINE=InnoDB COMMENT='顾客经营资料';
INSERT INTO customer_profiles(customer_id,customer_code) SELECT id,CONCAT('CUST-',id) FROM accounts WHERE account_role='CUSTOMER';

ALTER TABLE orders
    ADD COLUMN payment_expires_at TIMESTAMP(6) NULL COMMENT '支付截止时间',
    ADD COLUMN paid_at TIMESTAMP(6) NULL COMMENT '支付成功时间',
    ADD COLUMN closed_at TIMESTAMP(6) NULL COMMENT '关闭时间，历史未知为空',
    ADD COLUMN received_at TIMESTAMP(6) NULL COMMENT '确认收货时间，历史未知为空',
    ADD COLUMN close_reason VARCHAR(30) NULL COMMENT '关闭原因分类',
    ADD COLUMN updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间',
    ADD INDEX ix_order_expiry(order_status,payment_expires_at,id),
    ADD INDEX ix_order_customer_time(customer_id,created_at,id),
    ADD INDEX ix_order_time(created_at,id);
UPDATE orders SET payment_expires_at=TIMESTAMPADD(MINUTE,30,created_at) WHERE created_at IS NOT NULL;
UPDATE orders o JOIN order_events e ON e.order_id=o.id AND e.event_type='PAYMENT' SET o.paid_at=e.occurred_at;
UPDATE orders SET close_reason='LEGACY_UNKNOWN' WHERE order_status='CLOSED';

ALTER TABLE order_items
    ADD COLUMN product_id BIGINT NULL COMMENT '成交商品标识',
    ADD COLUMN product_code VARCHAR(40) NULL COMMENT '成交商品编码快照',
    ADD COLUMN specification VARCHAR(300) NOT NULL DEFAULT '' COMMENT '成交规格快照';
UPDATE order_items i JOIN skus s ON s.id=i.sku_id JOIN products p ON p.id=s.product_id
SET i.product_id=p.id,i.product_code=p.product_code;
ALTER TABLE order_items
    MODIFY product_id BIGINT NOT NULL COMMENT '成交商品标识',
    MODIFY product_code VARCHAR(40) NOT NULL COMMENT '成交商品编码快照',
    ADD FOREIGN KEY(product_id) REFERENCES products(id),
    ADD INDEX ix_item_sku(sku_id,order_id),
    ADD INDEX ix_item_category(category_id,order_id),
    ADD INDEX ix_item_product(product_id,order_id);

CREATE TABLE order_status_history (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY COMMENT '状态记录标识',
    order_id BIGINT NOT NULL COMMENT '订单标识',
    sequence_no BIGINT NOT NULL COMMENT '订单内顺序',
    from_status VARCHAR(30) NULL COMMENT '变更前状态',
    to_status VARCHAR(30) NOT NULL COMMENT '变更后状态',
    event_kind VARCHAR(30) NOT NULL COMMENT '事件类型',
    reason_code VARCHAR(40) NULL COMMENT '原因分类',
    actor_id BIGINT NULL COMMENT '操作账号',
    actor_type VARCHAR(20) NOT NULL COMMENT '操作身份',
    occurred_at TIMESTAMP(6) NULL COMMENT '发生时间，迁移快照为空',
    recorded_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '记录时间',
    idempotency_key VARCHAR(100) NOT NULL COMMENT '业务幂等键',
    UNIQUE(order_id,sequence_no), UNIQUE(order_id,idempotency_key),
    FOREIGN KEY(order_id) REFERENCES orders(id), FOREIGN KEY(actor_id) REFERENCES accounts(id),
    CHECK(event_kind IN ('CREATED','TRANSITION','MIGRATION_SNAPSHOT')),
    CHECK((event_kind='MIGRATION_SNAPSHOT' AND occurred_at IS NULL) OR (event_kind<>'MIGRATION_SNAPSHOT' AND occurred_at IS NOT NULL)),
    INDEX ix_history_state(to_status,occurred_at,order_id)
) ENGINE=InnoDB COMMENT='订单状态历史';
INSERT INTO order_status_history(order_id,sequence_no,to_status,event_kind,actor_type,idempotency_key)
SELECT id,1,order_status,'MIGRATION_SNAPSHOT','SYSTEM','migration-snapshot' FROM orders;

CREATE TABLE inventory_movements (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY COMMENT '流水标识',
    sku_id BIGINT NOT NULL COMMENT '规格标识',
    sequence_no BIGINT NOT NULL COMMENT '规格内库存序号',
    movement_type VARCHAR(30) NOT NULL COMMENT '变动类型',
    stock_delta INT NOT NULL COMMENT '库存变化量',
    reserved_delta INT NOT NULL COMMENT '预占变化量',
    stock_before INT NOT NULL COMMENT '变动前库存',
    stock_after INT NOT NULL COMMENT '变动后库存',
    reserved_before INT NOT NULL COMMENT '变动前预占',
    reserved_after INT NOT NULL COMMENT '变动后预占',
    order_id BIGINT NULL COMMENT '关联订单',
    source_type VARCHAR(30) NOT NULL COMMENT '业务来源类型',
    source_id VARCHAR(100) NOT NULL COMMENT '来源业务标识',
    idempotency_key VARCHAR(100) NOT NULL COMMENT '规格内幂等键',
    reason_code VARCHAR(40) NULL COMMENT '原因分类',
    remark VARCHAR(500) NULL COMMENT '调整备注',
    actor_id BIGINT NULL COMMENT '操作账号',
    actor_type VARCHAR(20) NOT NULL COMMENT '操作身份',
    occurred_at TIMESTAMP(6) NOT NULL COMMENT '发生时间',
    recorded_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '记录时间',
    UNIQUE(sku_id,sequence_no), UNIQUE(sku_id,idempotency_key),
    FOREIGN KEY(sku_id) REFERENCES skus(id), FOREIGN KEY(order_id) REFERENCES orders(id), FOREIGN KEY(actor_id) REFERENCES accounts(id),
    CHECK(movement_type IN ('OPENING','RESERVE','RELEASE','PAYMENT_DEDUCT','REFUND_RESTORE','MANUAL_ADJUST')),
    CHECK(stock_before>=reserved_before AND reserved_before>=0 AND stock_after>=reserved_after AND reserved_after>=0),
    CHECK(CAST(stock_before AS SIGNED)+stock_delta=stock_after AND CAST(reserved_before AS SIGNED)+reserved_delta=reserved_after),
    CHECK(movement_type='OPENING' OR stock_delta<>0 OR reserved_delta<>0),
    CHECK((movement_type IN ('RESERVE','RELEASE','PAYMENT_DEDUCT','REFUND_RESTORE') AND order_id IS NOT NULL) OR (movement_type IN ('OPENING','MANUAL_ADJUST') AND order_id IS NULL)),
    INDEX ix_movement_sku_time(sku_id,occurred_at,sequence_no),
    INDEX ix_movement_order(order_id,movement_type,sku_id),
    INDEX ix_movement_type(movement_type,occurred_at,sku_id)
) ENGINE=InnoDB COMMENT='库存与预占变动流水';
SET @inventory_opening_time=CURRENT_TIMESTAMP(6);
INSERT INTO inventory_movements(sku_id,sequence_no,movement_type,stock_delta,reserved_delta,stock_before,stock_after,reserved_before,reserved_after,source_type,source_id,idempotency_key,actor_type,occurred_at)
SELECT id,1,'OPENING',stock_quantity,reserved_quantity,0,stock_quantity,0,reserved_quantity,'MIGRATION',CAST(id AS CHAR),'opening','SYSTEM',@inventory_opening_time FROM skus;
UPDATE skus SET inventory_version=1,inventory_opened_at=@inventory_opening_time;

CREATE TABLE payment_attempts (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY COMMENT '支付尝试标识',
    order_id BIGINT NOT NULL COMMENT '订单标识',
    attempt_no INT NOT NULL COMMENT '订单内尝试顺序',
    idempotency_key VARCHAR(100) NOT NULL COMMENT '请求幂等键',
    amount DECIMAL(12,2) NOT NULL COMMENT '本次支付金额',
    status VARCHAR(20) NOT NULL COMMENT '执行状态',
    failure_code VARCHAR(40) NULL COMMENT '受控失败码',
    requested_at TIMESTAMP(6) NOT NULL COMMENT '请求时间',
    completed_at TIMESTAMP(6) NULL COMMENT '完成时间',
    source VARCHAR(20) NOT NULL DEFAULT 'LIVE' COMMENT '记录来源',
    successful_order_id BIGINT GENERATED ALWAYS AS (CASE WHEN status='SUCCEEDED' THEN order_id END) VIRTUAL COMMENT '成功支付唯一订单',
    UNIQUE(order_id,attempt_no), UNIQUE(order_id,idempotency_key), UNIQUE(successful_order_id),
    FOREIGN KEY(order_id) REFERENCES orders(id),
    CHECK(amount>=0 AND attempt_no>0), CHECK(status IN ('PENDING','SUCCEEDED','FAILED')),
    CHECK(source IN ('LIVE','LEGACY_IMPORT')),
    CHECK((status='PENDING' AND completed_at IS NULL) OR (status<>'PENDING' AND completed_at IS NOT NULL AND completed_at>=requested_at)),
    CHECK((status='FAILED' AND failure_code IS NOT NULL) OR (status<>'FAILED' AND failure_code IS NULL)),
    INDEX ix_payment_attempt_status(status,completed_at,order_id)
) ENGINE=InnoDB COMMENT='支付执行尝试';
INSERT INTO payment_attempts(order_id,attempt_no,idempotency_key,amount,status,requested_at,completed_at,source)
SELECT order_id,1,'legacy-payment',amount,'SUCCEEDED',occurred_at,occurred_at,'LEGACY_IMPORT' FROM order_events WHERE event_type='PAYMENT';

ALTER TABLE order_refunds
    DROP CHECK order_refunds_chk_1,
    MODIFY active_order_id BIGINT GENERATED ALWAYS AS (CASE WHEN refund_status IN ('REQUESTED','APPROVED','FAILED') THEN order_id END) VIRTUAL COMMENT '活动退款唯一订单',
    ADD COLUMN reason_code VARCHAR(40) NOT NULL DEFAULT 'LEGACY_UNKNOWN' COMMENT '退款原因分类',
    ADD COLUMN requested_amount DECIMAL(12,2) NULL COMMENT '整单申请退款金额',
    ADD COLUMN completed_at TIMESTAMP(6) NULL COMMENT '退款成功时间',
    ADD COLUMN updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '更新时间',
    ADD UNIQUE(id,order_id),
    ADD CHECK(refund_status IN ('REQUESTED','APPROVED','REJECTED','REFUNDED','FAILED')),
    ADD INDEX ix_refund_status(refund_status,requested_at,id);
UPDATE order_refunds r JOIN orders o ON o.id=r.order_id SET r.requested_amount=o.total_amount;
ALTER TABLE order_refunds MODIFY requested_amount DECIMAL(12,2) NOT NULL COMMENT '整单申请退款金额', ADD CHECK(requested_amount>=0);
INSERT INTO business_migration_guard
SELECT COUNT(*) FROM order_events e WHERE e.event_type='REFUND' AND (SELECT COUNT(*) FROM order_refunds r WHERE r.order_id=e.order_id AND r.refund_status='REFUNDED')<>1;
UPDATE order_refunds r JOIN order_events e ON e.order_id=r.order_id AND e.event_type='REFUND'
SET r.completed_at=e.occurred_at WHERE r.refund_status='REFUNDED';

CREATE TABLE refund_attempts (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY COMMENT '退款尝试标识',
    refund_id BIGINT NOT NULL COMMENT '退款申请标识',
    order_id BIGINT NOT NULL COMMENT '订单标识',
    attempt_no INT NOT NULL COMMENT '申请内尝试顺序',
    idempotency_key VARCHAR(100) NOT NULL COMMENT '请求幂等键',
    amount DECIMAL(12,2) NOT NULL COMMENT '本次退款金额',
    status VARCHAR(20) NOT NULL COMMENT '执行状态',
    failure_code VARCHAR(40) NULL COMMENT '受控失败码',
    requested_at TIMESTAMP(6) NOT NULL COMMENT '请求时间',
    completed_at TIMESTAMP(6) NULL COMMENT '完成时间',
    source VARCHAR(20) NOT NULL DEFAULT 'LIVE' COMMENT '记录来源',
    successful_refund_id BIGINT GENERATED ALWAYS AS (CASE WHEN status='SUCCEEDED' THEN refund_id END) VIRTUAL COMMENT '成功退款唯一申请',
    UNIQUE(refund_id,attempt_no), UNIQUE(refund_id,idempotency_key), UNIQUE(successful_refund_id),
    FOREIGN KEY(refund_id,order_id) REFERENCES order_refunds(id,order_id),
    CHECK(amount>=0 AND attempt_no>0), CHECK(status IN ('PENDING','SUCCEEDED','FAILED')),
    CHECK(source IN ('LIVE','LEGACY_IMPORT')),
    CHECK((status='PENDING' AND completed_at IS NULL) OR (status<>'PENDING' AND completed_at IS NOT NULL AND completed_at>=requested_at)),
    CHECK((status='FAILED' AND failure_code IS NOT NULL) OR (status<>'FAILED' AND failure_code IS NULL)),
    INDEX ix_refund_attempt_status(status,completed_at,order_id)
) ENGINE=InnoDB COMMENT='退款执行尝试';
INSERT INTO refund_attempts(refund_id,order_id,attempt_no,idempotency_key,amount,status,requested_at,completed_at,source)
SELECT r.id,r.order_id,1,'legacy-refund',e.amount,'SUCCEEDED',e.occurred_at,e.occurred_at,'LEGACY_IMPORT'
FROM order_refunds r JOIN order_events e ON e.order_id=r.order_id AND e.event_type='REFUND' WHERE r.refund_status='REFUNDED';
ALTER TABLE order_shipments
    ADD COLUMN received_at TIMESTAMP(6) NULL COMMENT '顾客确认收货时间',
    ADD INDEX ix_shipment_carrier(carrier,shipped_at,order_id);
DROP TEMPORARY TABLE business_migration_guard;
