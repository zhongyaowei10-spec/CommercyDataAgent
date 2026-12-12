-- 只保存获准经营目录；查询账号和独立schema由部署脚本创建。
CREATE TABLE schema_releases (
 version VARCHAR(40) NOT NULL PRIMARY KEY COMMENT '目录版本',
 migration_version VARCHAR(40) NOT NULL COMMENT '兼容迁移版本',
 view_digest VARCHAR(64) NOT NULL COMMENT '目录定义摘要',
 status VARCHAR(20) NOT NULL COMMENT '发布状态',
 query_contract_version VARCHAR(40) NOT NULL COMMENT '查询协议版本',
 created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '创建时间',
 published_at TIMESTAMP(6) NULL COMMENT '发布时间',
 CHECK(status IN ('DRAFT','PUBLISHED','RETIRED'))
) ENGINE=InnoDB COMMENT='问数目录发布版本';
CREATE TABLE schema_tables (
 version VARCHAR(40) NOT NULL COMMENT '目录版本',
 table_id VARCHAR(60) NOT NULL COMMENT '稳定表标识',
 physical_schema VARCHAR(64) NOT NULL COMMENT '授权查询库',
 physical_table VARCHAR(64) NOT NULL COMMENT '授权视图名称',
 business_domain VARCHAR(40) NOT NULL COMMENT '业务域',
 description VARCHAR(500) NOT NULL COMMENT '表含义与记录粒度',
 primary_columns JSON NOT NULL COMMENT '主键列清单',
 PRIMARY KEY(version,table_id), UNIQUE(version,physical_schema,physical_table),
 FOREIGN KEY(version) REFERENCES schema_releases(version)
) ENGINE=InnoDB COMMENT='授权业务表目录';
CREATE TABLE schema_columns (
 version VARCHAR(40) NOT NULL COMMENT '目录版本',
 table_id VARCHAR(60) NOT NULL COMMENT '所属表标识',
 column_id VARCHAR(64) NOT NULL COMMENT '稳定列标识',
 physical_column VARCHAR(64) NOT NULL COMMENT '物理列名',
 data_type VARCHAR(100) NOT NULL COMMENT '数据库类型',
 nullable BOOLEAN NOT NULL COMMENT '是否可空',
 unit VARCHAR(20) NULL COMMENT '计量单位',
 description VARCHAR(500) NOT NULL COMMENT '业务含义',
 sensitivity VARCHAR(20) NOT NULL DEFAULT 'BUSINESS' COMMENT '敏感级别',
 PRIMARY KEY(version,table_id,column_id), UNIQUE(version,table_id,physical_column),
 FOREIGN KEY(version,table_id) REFERENCES schema_tables(version,table_id)
) ENGINE=InnoDB COMMENT='授权字段目录';
CREATE TABLE schema_relations (
 version VARCHAR(40) NOT NULL COMMENT '目录版本',
 relation_id VARCHAR(60) NOT NULL COMMENT '关系标识',
 source_table VARCHAR(60) NOT NULL COMMENT '关联来源表',
 target_table VARCHAR(60) NOT NULL COMMENT '关联目标表',
 source_columns JSON NOT NULL COMMENT '来源字段有序清单',
 target_columns JSON NOT NULL COMMENT '目标字段有序清单',
 cardinality VARCHAR(20) NOT NULL COMMENT '来源到目标基数',
 description VARCHAR(500) NOT NULL COMMENT '关联与聚合约束',
 PRIMARY KEY(version,relation_id),
 FOREIGN KEY(version,source_table) REFERENCES schema_tables(version,table_id),
 FOREIGN KEY(version,target_table) REFERENCES schema_tables(version,table_id)
) ENGINE=InnoDB COMMENT='授权表关联目录';
CREATE TABLE schema_release_bindings (
 release_version VARCHAR(40) NOT NULL PRIMARY KEY COMMENT '知识规则版本',
 schema_release_version VARCHAR(40) NOT NULL COMMENT '绑定目录版本',
 FOREIGN KEY(release_version) REFERENCES analytics_releases(version),
 FOREIGN KEY(schema_release_version) REFERENCES schema_releases(version)
) ENGINE=InnoDB COMMENT='规则与目录版本绑定';
CREATE TABLE analytics_data_coverage (
 domain_code VARCHAR(40) NOT NULL PRIMARY KEY COMMENT '事实覆盖域',
 known_from TIMESTAMP(6) NULL COMMENT '已知历史起点',
 history_complete BOOLEAN NOT NULL DEFAULT FALSE COMMENT '历史是否完整',
 last_checked_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT '最近核验时间',
 provenance VARCHAR(100) NOT NULL COMMENT '覆盖依据'
) ENGINE=InnoDB COMMENT='经营事实历史覆盖声明';
INSERT INTO analytics_data_coverage(domain_code,known_from,history_complete,provenance) VALUES
 ('PAYMENT_HISTORY',NULL,FALSE,'迁移前购买历史完整性未知'),
 ('PAYMENT_ATTEMPTS',CURRENT_TIMESTAMP(6),FALSE,'仅记录上线后的真实尝试'),
 ('ORDER_HISTORY',CURRENT_TIMESTAMP(6),FALSE,'旧订单仅有迁移快照');
INSERT INTO schema_releases(version,migration_version,view_digest,status,query_contract_version,published_at)
 VALUES('S1','010','pending','PUBLISHED','SQL-1',CURRENT_TIMESTAMP(6));
CREATE VIEW q_categories AS SELECT id,category_code,name,active,created_at,updated_at FROM categories;
INSERT INTO schema_tables VALUES('S1','q_categories','commerce_query','q_categories','CATALOG','一行一个当前分类','["id"]');
CREATE VIEW q_products AS SELECT id,product_code,name,category_id,status,created_at,updated_at FROM products;
INSERT INTO schema_tables VALUES('S1','q_products','commerce_query','q_products','CATALOG','一行一个当前商品，非成交历史','["id"]');
CREATE VIEW q_skus AS SELECT id,sku_code,name,product_id,category_id,specification,unit_price,status,stock_quantity,reserved_quantity,inventory_version,inventory_opened_at FROM skus;
INSERT INTO schema_tables VALUES('S1','q_skus','commerce_query','q_skus','INVENTORY','一行一个SKU当前余额，可售=stock_quantity-reserved_quantity；支付时扣库存','["id"]');
CREATE VIEW q_customers AS SELECT customer_id,customer_code,registered_at FROM customer_profiles;
INSERT INTO schema_tables VALUES('S1','q_customers','commerce_query','q_customers','CUSTOMER','一行一个客户；注册时间未知为空，首购取成功支付，不读认证账号','["customer_id"]');
CREATE VIEW q_orders AS SELECT id,order_number,customer_id,order_status,total_amount,created_at,payment_expires_at,paid_at,closed_at,received_at,close_reason FROM orders;
INSERT INTO schema_tables VALUES('S1','q_orders','commerce_query','q_orders','ORDER','一行一个订单，金额关联明细前先聚合，状态为当前快照','["id"]');
CREATE VIEW q_order_items AS SELECT order_id,sku_id,sku_code,product_name,category_id,category_name,unit_price,quantity,product_id,product_code,specification FROM order_items;
INSERT INTO schema_tables VALUES('S1','q_order_items','commerce_query','q_order_items','ORDER','一行一个订单SKU成交快照，历史分类优先本表；明细金额=unit_price*quantity','["order_id", "sku_id"]');
CREATE VIEW q_order_status_history AS SELECT id,order_id,sequence_no,from_status,to_status,event_kind,reason_code,occurred_at,recorded_at FROM order_status_history;
INSERT INTO schema_tables VALUES('S1','q_order_status_history','commerce_query','q_order_status_history','ORDER','一行一次状态迁移，迁移快照不是历史发生时间','["id"]');
CREATE VIEW q_payment_attempts AS SELECT id,order_id,attempt_no,amount,status,failure_code,requested_at,completed_at,source FROM payment_attempts;
INSERT INTO schema_tables VALUES('S1','q_payment_attempts','commerce_query','q_payment_attempts','PAYMENT','一行一次支付尝试，LEGACY_IMPORT不参与尝试成功率，不能累计为实付','["id"]');
CREATE VIEW q_refund_attempts AS SELECT id,refund_id,order_id,attempt_no,amount,status,failure_code,requested_at,completed_at,source FROM refund_attempts;
INSERT INTO schema_tables VALUES('S1','q_refund_attempts','commerce_query','q_refund_attempts','REFUND','一行一次退款尝试，失败不计退款也不回补库存','["id"]');
CREATE VIEW q_order_events AS SELECT order_id,event_type,amount,occurred_at FROM order_events;
INSERT INTO schema_tables VALUES('S1','q_order_events','commerce_query','q_order_events','PAYMENT','一行一个订单成功事件PAYMENT或REFUND，实付和退款分别计','["order_id", "event_type"]');
CREATE VIEW q_order_refunds AS SELECT id,order_id,refund_status,reason_code,requested_amount,requested_at,reviewed_at,completed_at FROM order_refunds;
INSERT INTO schema_tables VALUES('S1','q_order_refunds','commerce_query','q_order_refunds','REFUND','一行一次申请，驳回再申请不同记录，FAILED仍活动','["id"]');
CREATE VIEW q_order_shipments AS SELECT order_id,carrier,shipped_at,received_at FROM order_shipments;
INSERT INTO schema_tables VALUES('S1','q_order_shipments','commerce_query','q_order_shipments','FULFILLMENT','一行一个订单整单发货，收货为顾客确认非物流签收','["order_id"]');
CREATE VIEW q_inventory_movements AS SELECT id,sku_id,sequence_no,movement_type,stock_delta,reserved_delta,stock_before,stock_after,reserved_before,reserved_after,order_id,reason_code,occurred_at FROM inventory_movements;
INSERT INTO schema_tables VALUES('S1','q_inventory_movements','commerce_query','q_inventory_movements','INVENTORY','一行一次SKU变动，按sequence_no排序，OPENING之前不可还原历史库存','["id"]');
INSERT INTO schema_columns(version,table_id,column_id,physical_column,data_type,nullable,unit,description)
SELECT 'S1',c.table_name,c.column_name,c.column_name,c.column_type,c.is_nullable='YES',
 CASE WHEN c.column_name IN ('amount','total_amount','unit_price','requested_amount') THEN '元' ELSE NULL END,
 COALESCE(NULLIF(c.column_comment,''),CONCAT(c.table_name,'.',c.column_name))
FROM information_schema.columns c JOIN schema_tables t ON t.version='S1' AND t.physical_table=c.table_name
WHERE c.table_schema=DATABASE();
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
SET SESSION group_concat_max_len=65535;
UPDATE schema_releases SET view_digest=(SELECT SHA2(GROUP_CONCAT(CONCAT(table_id,':',physical_column,':',data_type) ORDER BY table_id,physical_column SEPARATOR '|'),256) FROM schema_columns WHERE version='S1') WHERE version='S1';
INSERT INTO schema_release_bindings VALUES('V1','S1');
