-- 首次初始化种子由 Flyway 版本保护，不在重启时覆盖管理员修改。

SET LOCAL search_path = pg_catalog, commerce, knowledge, evaluation;

INSERT INTO analytics_fields VALUES
('LINE_AMOUNT', '成交明细金额', 'DECIMAL', '元', '下单快照单价乘数量，整单退款按相同明细拆分'),
('QUANTITY', '成交数量', 'INTEGER', '件', '订单明细快照数量'),
('ORDER_ID', '订单标识', 'IDENTIFIER', '笔', '在当前统计范围内去重'),
('EVENT_OCCURRED_AT', '成功事件时间', 'TIMESTAMP', NULL, '支付或退款成功时间，区间按北京时间解析'),
('ORDER_CREATED_AT', '下单时间', 'TIMESTAMP', NULL, '订单创建时间，历史未知值不归入具体日期'),
('SKU_ID', '成交商品', 'IDENTIFIER', NULL, '订单明细保存的 SKU 标识'),
('CATEGORY_ID', '成交主分类', 'IDENTIFIER', NULL, '订单明细快照的主分类标识'),
('PRODUCT_NAME', '成交商品名称', 'TEXT', NULL, '订单成交快照名称');

INSERT INTO analytics_releases (version) VALUES ('V1');

INSERT INTO analytics_active_release VALUES (1, 'V1');

INSERT INTO analytics_rules (release_version,metric_id,label,event_type,time_field,value_field,aggregation) VALUES
('V1','paidAmount','实付金额','PAYMENT','EVENT_OCCURRED_AT','LINE_AMOUNT','SUM'),
('V1','paidOrders','支付订单数','PAYMENT','EVENT_OCCURRED_AT','ORDER_ID','COUNT_DISTINCT'),
('V1','quantity','销量','PAYMENT','EVENT_OCCURRED_AT','QUANTITY','SUM'),
('V1','refundAmount','退款金额','REFUND','EVENT_OCCURRED_AT','LINE_AMOUNT','SUM');

INSERT INTO knowledge_release_entries VALUES
('V1','00000000-0000-0000-0000-000000000001','METRIC_DEFINITION','实付金额','按支付成功时间汇总成交明细金额，退款单独计算。','paidAmount',NULL),
('V1','00000000-0000-0000-0000-000000000002','BUSINESS_ALIAS','付款金额','付款金额表示实付金额。','paidAmount',NULL),
('V1','00000000-0000-0000-0000-000000000003','QUESTION_EXAMPLE','最近七天实付多少','查询最近七天实付金额并按天展示。','paidAmount','QUERY'),
('V1','00000000-0000-0000-0000-000000000004','FIELD_DEFINITION','成交明细金额','使用下单时的单价乘数量，按原主分类归属。','LINE_AMOUNT',NULL);

INSERT INTO knowledge_release_entries VALUES
('V1','00000000-0000-0000-0000-000000000005','METRIC_DEFINITION','退款金额','汇总退款成功事件，退款不回写实付金额。','refundAmount',NULL),
('V1','00000000-0000-0000-0000-000000000006','FIELD_DEFINITION','成功事件时间','按规则事件类型采用支付成功或退款成功的时间，按北京时间半开区间归属。','EVENT_OCCURRED_AT',NULL),
('V1','00000000-0000-0000-0000-000000000007','BUSINESS_ALIAS','实付','支付成功的成交金额。','paidAmount',NULL),
('V1','00000000-0000-0000-0000-000000000008','BUSINESS_ALIAS','销量','成交商品数量。','quantity',NULL),
('V1','00000000-0000-0000-0000-000000000009','BUSINESS_ALIAS','支付订单数','统计范围内支付订单去重数。','paidOrders',NULL);

INSERT INTO analytics_data_coverage(domain_code,known_from,history_complete,provenance) VALUES
 ('PAYMENT_HISTORY',NULL,FALSE,'迁移前购买历史完整性未知'),
 ('PAYMENT_ATTEMPTS',CURRENT_TIMESTAMP(6),FALSE,'仅记录上线后的真实尝试'),
 ('ORDER_HISTORY',CURRENT_TIMESTAMP(6),FALSE,'旧订单仅有迁移快照');

INSERT INTO schema_releases(version,migration_version,view_digest,status,query_contract_version,published_at)
 VALUES('S1','PG-001','pending','PUBLISHED','PG-SQL-1',CURRENT_TIMESTAMP(6));

INSERT INTO schema_tables VALUES('S1','q_categories','analytics_query','q_categories','CATALOG','一行一个当前分类','["id"]');

INSERT INTO schema_tables VALUES('S1','q_products','analytics_query','q_products','CATALOG','一行一个当前商品，非成交历史','["id"]');

INSERT INTO schema_tables VALUES('S1','q_skus','analytics_query','q_skus','INVENTORY','一行一个SKU当前余额，可售=stock_quantity-reserved_quantity；支付时扣库存','["id"]');

INSERT INTO schema_tables VALUES('S1','q_customers','analytics_query','q_customers','CUSTOMER','一行一个客户；注册时间未知为空，首购取成功支付，不读认证账号','["customer_id"]');

INSERT INTO schema_tables VALUES('S1','q_orders','analytics_query','q_orders','ORDER','一行一个订单，金额关联明细前先聚合，状态为当前快照','["id"]');

INSERT INTO schema_tables VALUES('S1','q_order_items','analytics_query','q_order_items','ORDER','一行一个订单SKU成交快照，历史分类优先本表；明细金额=unit_price*quantity','["order_id", "sku_id"]');

INSERT INTO schema_tables VALUES('S1','q_order_status_history','analytics_query','q_order_status_history','ORDER','一行一次状态迁移，迁移快照不是历史发生时间','["id"]');

INSERT INTO schema_tables VALUES('S1','q_payment_attempts','analytics_query','q_payment_attempts','PAYMENT','一行一次支付尝试，LEGACY_IMPORT不参与尝试成功率，不能累计为实付','["id"]');

INSERT INTO schema_tables VALUES('S1','q_refund_attempts','analytics_query','q_refund_attempts','REFUND','一行一次退款尝试，失败不计退款也不回补库存','["id"]');

INSERT INTO schema_tables VALUES('S1','q_order_events','analytics_query','q_order_events','PAYMENT','一行一个订单成功事件PAYMENT或REFUND，实付和退款分别计','["order_id", "event_type"]');

INSERT INTO schema_tables VALUES('S1','q_order_refunds','analytics_query','q_order_refunds','REFUND','一行一次申请，驳回再申请不同记录，FAILED仍活动','["id"]');

INSERT INTO schema_tables VALUES('S1','q_order_shipments','analytics_query','q_order_shipments','FULFILLMENT','一行一个订单整单发货，收货为顾客确认非物流签收','["order_id"]');

INSERT INTO schema_tables VALUES('S1','q_inventory_movements','analytics_query','q_inventory_movements','INVENTORY','一行一次SKU变动，按sequence_no排序，OPENING之前不可还原历史库存','["id"]');

INSERT INTO schema_relations VALUES('S1','REL-1','q_products','q_categories','["category_id"]','["id"]','N:1','先按目标粒度聚合，避免一对多关联重复计数');

INSERT INTO schema_relations VALUES('S1','REL-2','q_skus','q_products','["product_id"]','["id"]','N:1','先按目标粒度聚合，避免一对多关联重复计数');

INSERT INTO schema_relations VALUES('S1','REL-3','q_skus','q_categories','["category_id"]','["id"]','N:1','先按目标粒度聚合，避免一对多关联重复计数');

INSERT INTO schema_relations VALUES('S1','REL-4','q_orders','q_customers','["customer_id"]','["customer_id"]','N:1','先按目标粒度聚合，避免一对多关联重复计数');

INSERT INTO schema_relations VALUES('S1','REL-5','q_order_items','q_orders','["order_id"]','["id"]','N:1','先按目标粒度聚合，避免一对多关联重复计数');

INSERT INTO schema_relations VALUES('S1','REL-6','q_order_items','q_skus','["sku_id"]','["id"]','N:1','先按目标粒度聚合，避免一对多关联重复计数');

INSERT INTO schema_relations VALUES('S1','REL-7','q_order_items','q_products','["product_id"]','["id"]','N:1','先按目标粒度聚合，避免一对多关联重复计数');

INSERT INTO schema_relations VALUES('S1','REL-8','q_order_items','q_categories','["category_id"]','["id"]','N:1','先按目标粒度聚合，避免一对多关联重复计数');

INSERT INTO schema_relations VALUES('S1','REL-9','q_order_status_history','q_orders','["order_id"]','["id"]','N:1','先按目标粒度聚合，避免一对多关联重复计数');

INSERT INTO schema_relations VALUES('S1','REL-10','q_payment_attempts','q_orders','["order_id"]','["id"]','N:1','先按目标粒度聚合，避免一对多关联重复计数');

INSERT INTO schema_relations VALUES('S1','REL-11','q_order_events','q_orders','["order_id"]','["id"]','N:1','先按目标粒度聚合，避免一对多关联重复计数');

INSERT INTO schema_relations VALUES('S1','REL-12','q_order_refunds','q_orders','["order_id"]','["id"]','N:1','先按目标粒度聚合，避免一对多关联重复计数');

INSERT INTO schema_relations VALUES('S1','REL-13','q_refund_attempts','q_orders','["order_id"]','["id"]','N:1','先按目标粒度聚合，避免一对多关联重复计数');

INSERT INTO schema_relations VALUES('S1','REL-14','q_refund_attempts','q_order_refunds','["refund_id", "order_id"]','["id", "order_id"]','N:1','先按目标粒度聚合，避免一对多关联重复计数');

INSERT INTO schema_relations VALUES('S1','REL-15','q_order_shipments','q_orders','["order_id"]','["id"]','N:1','先按目标粒度聚合，避免一对多关联重复计数');

INSERT INTO schema_relations VALUES('S1','REL-16','q_inventory_movements','q_skus','["sku_id"]','["id"]','N:1','先按目标粒度聚合，避免一对多关联重复计数');

INSERT INTO schema_relations VALUES('S1','REL-17','q_inventory_movements','q_orders','["order_id"]','["id"]','N:1','先按目标粒度聚合，避免一对多关联重复计数');

INSERT INTO schema_release_bindings VALUES('V1','S1');

UPDATE knowledge.analytics_releases SET activated_at=created_at WHERE version='V1';

INSERT INTO knowledge.schema_columns(version,table_id,column_id,physical_column,data_type,nullable,unit,description)
SELECT 'S1',c.table_name,c.column_name,c.column_name,c.data_type,c.is_nullable='YES',
CASE WHEN c.column_name IN ('amount','total_amount','unit_price','requested_amount') THEN '元' ELSE NULL END,
concat(c.table_name,'.',c.column_name)
FROM information_schema.columns c JOIN knowledge.schema_tables t ON t.version='S1' AND t.physical_table=c.table_name
WHERE c.table_schema='analytics_query';

UPDATE knowledge.schema_releases SET view_digest=(SELECT encode(sha256(convert_to(string_agg(table_id||':'||physical_column||':'||data_type,'|' ORDER BY table_id,physical_column),'UTF8')),'hex') FROM knowledge.schema_columns WHERE version='S1') WHERE version='S1';
