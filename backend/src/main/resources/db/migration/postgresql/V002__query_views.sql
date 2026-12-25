-- 授权视图只暴露经营字段，owner 为受控迁移角色。

SET LOCAL search_path = pg_catalog, commerce, knowledge, evaluation;

CREATE VIEW analytics_query.q_categories AS SELECT id,category_code,name,active,created_at,updated_at FROM commerce.categories;

CREATE VIEW analytics_query.q_products AS SELECT id,product_code,name,category_id,status,created_at,updated_at FROM commerce.products;

CREATE VIEW analytics_query.q_skus AS SELECT id,sku_code,name,product_id,category_id,specification,unit_price,status,stock_quantity,reserved_quantity,inventory_version,inventory_opened_at FROM commerce.skus;

CREATE VIEW analytics_query.q_customers AS SELECT customer_id,customer_code,registered_at FROM commerce.customer_profiles;

CREATE VIEW analytics_query.q_orders AS SELECT id,order_number,customer_id,order_status,total_amount,created_at,payment_expires_at,paid_at,closed_at,received_at,close_reason FROM commerce.orders;

CREATE VIEW analytics_query.q_order_items AS SELECT order_id,sku_id,sku_code,product_name,category_id,category_name,unit_price,quantity,product_id,product_code,specification FROM commerce.order_items;

CREATE VIEW analytics_query.q_order_status_history AS SELECT id,order_id,sequence_no,from_status,to_status,event_kind,reason_code,occurred_at,recorded_at FROM commerce.order_status_history;

CREATE VIEW analytics_query.q_payment_attempts AS SELECT id,order_id,attempt_no,amount,status,failure_code,requested_at,completed_at,source FROM commerce.payment_attempts;

CREATE VIEW analytics_query.q_refund_attempts AS SELECT id,refund_id,order_id,attempt_no,amount,status,failure_code,requested_at,completed_at,source FROM commerce.refund_attempts;

CREATE VIEW analytics_query.q_order_events AS SELECT order_id,event_type,amount,occurred_at FROM commerce.order_events;

CREATE VIEW analytics_query.q_order_refunds AS SELECT id,order_id,refund_status,reason_code,requested_amount,requested_at,reviewed_at,completed_at FROM commerce.order_refunds;

CREATE VIEW analytics_query.q_order_shipments AS SELECT order_id,carrier,shipped_at,received_at FROM commerce.order_shipments;

CREATE VIEW analytics_query.q_inventory_movements AS SELECT id,sku_id,sequence_no,movement_type,stock_delta,reserved_delta,stock_before,stock_after,reserved_before,reserved_after,order_id,reason_code,occurred_at FROM commerce.inventory_movements;
