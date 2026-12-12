-- 管理员执行；先创建具有强密码的 commerce_query 账号（本文件不包含口令）。
-- 默认业务库 commerce；使用其他库名时先按部署环境替换，再人工审阅执行。
CREATE DATABASE IF NOT EXISTS commerce_query CHARACTER SET utf8mb4;
CREATE USER IF NOT EXISTS 'commerce_view_definer'@'%' ACCOUNT LOCK;
GRANT SELECT (id,category_code,name,active,created_at,updated_at) ON commerce.categories TO 'commerce_view_definer'@'%';
CREATE OR REPLACE DEFINER='commerce_view_definer'@'%' SQL SECURITY DEFINER VIEW commerce_query.q_categories AS SELECT id,category_code,name,active,created_at,updated_at FROM commerce.categories;
GRANT SELECT ON commerce_query.q_categories TO 'commerce_query'@'%';
GRANT SELECT (id,product_code,name,category_id,status,created_at,updated_at) ON commerce.products TO 'commerce_view_definer'@'%';
CREATE OR REPLACE DEFINER='commerce_view_definer'@'%' SQL SECURITY DEFINER VIEW commerce_query.q_products AS SELECT id,product_code,name,category_id,status,created_at,updated_at FROM commerce.products;
GRANT SELECT ON commerce_query.q_products TO 'commerce_query'@'%';
GRANT SELECT (id,sku_code,name,product_id,category_id,specification,unit_price,status,stock_quantity,reserved_quantity,inventory_version,inventory_opened_at) ON commerce.skus TO 'commerce_view_definer'@'%';
CREATE OR REPLACE DEFINER='commerce_view_definer'@'%' SQL SECURITY DEFINER VIEW commerce_query.q_skus AS SELECT id,sku_code,name,product_id,category_id,specification,unit_price,status,stock_quantity,reserved_quantity,inventory_version,inventory_opened_at FROM commerce.skus;
GRANT SELECT ON commerce_query.q_skus TO 'commerce_query'@'%';
GRANT SELECT (customer_id,customer_code,registered_at) ON commerce.customer_profiles TO 'commerce_view_definer'@'%';
CREATE OR REPLACE DEFINER='commerce_view_definer'@'%' SQL SECURITY DEFINER VIEW commerce_query.q_customers AS SELECT customer_id,customer_code,registered_at FROM commerce.customer_profiles;
GRANT SELECT ON commerce_query.q_customers TO 'commerce_query'@'%';
GRANT SELECT (id,order_number,customer_id,order_status,total_amount,created_at,payment_expires_at,paid_at,closed_at,received_at,close_reason) ON commerce.orders TO 'commerce_view_definer'@'%';
CREATE OR REPLACE DEFINER='commerce_view_definer'@'%' SQL SECURITY DEFINER VIEW commerce_query.q_orders AS SELECT id,order_number,customer_id,order_status,total_amount,created_at,payment_expires_at,paid_at,closed_at,received_at,close_reason FROM commerce.orders;
GRANT SELECT ON commerce_query.q_orders TO 'commerce_query'@'%';
GRANT SELECT (order_id,sku_id,sku_code,product_name,category_id,category_name,unit_price,quantity,product_id,product_code,specification) ON commerce.order_items TO 'commerce_view_definer'@'%';
CREATE OR REPLACE DEFINER='commerce_view_definer'@'%' SQL SECURITY DEFINER VIEW commerce_query.q_order_items AS SELECT order_id,sku_id,sku_code,product_name,category_id,category_name,unit_price,quantity,product_id,product_code,specification FROM commerce.order_items;
GRANT SELECT ON commerce_query.q_order_items TO 'commerce_query'@'%';
GRANT SELECT (id,order_id,sequence_no,from_status,to_status,event_kind,reason_code,occurred_at,recorded_at) ON commerce.order_status_history TO 'commerce_view_definer'@'%';
CREATE OR REPLACE DEFINER='commerce_view_definer'@'%' SQL SECURITY DEFINER VIEW commerce_query.q_order_status_history AS SELECT id,order_id,sequence_no,from_status,to_status,event_kind,reason_code,occurred_at,recorded_at FROM commerce.order_status_history;
GRANT SELECT ON commerce_query.q_order_status_history TO 'commerce_query'@'%';
GRANT SELECT (id,order_id,attempt_no,amount,status,failure_code,requested_at,completed_at,source) ON commerce.payment_attempts TO 'commerce_view_definer'@'%';
CREATE OR REPLACE DEFINER='commerce_view_definer'@'%' SQL SECURITY DEFINER VIEW commerce_query.q_payment_attempts AS SELECT id,order_id,attempt_no,amount,status,failure_code,requested_at,completed_at,source FROM commerce.payment_attempts;
GRANT SELECT ON commerce_query.q_payment_attempts TO 'commerce_query'@'%';
GRANT SELECT (id,refund_id,order_id,attempt_no,amount,status,failure_code,requested_at,completed_at,source) ON commerce.refund_attempts TO 'commerce_view_definer'@'%';
CREATE OR REPLACE DEFINER='commerce_view_definer'@'%' SQL SECURITY DEFINER VIEW commerce_query.q_refund_attempts AS SELECT id,refund_id,order_id,attempt_no,amount,status,failure_code,requested_at,completed_at,source FROM commerce.refund_attempts;
GRANT SELECT ON commerce_query.q_refund_attempts TO 'commerce_query'@'%';
GRANT SELECT (order_id,event_type,amount,occurred_at) ON commerce.order_events TO 'commerce_view_definer'@'%';
CREATE OR REPLACE DEFINER='commerce_view_definer'@'%' SQL SECURITY DEFINER VIEW commerce_query.q_order_events AS SELECT order_id,event_type,amount,occurred_at FROM commerce.order_events;
GRANT SELECT ON commerce_query.q_order_events TO 'commerce_query'@'%';
GRANT SELECT (id,order_id,refund_status,reason_code,requested_amount,requested_at,reviewed_at,completed_at) ON commerce.order_refunds TO 'commerce_view_definer'@'%';
CREATE OR REPLACE DEFINER='commerce_view_definer'@'%' SQL SECURITY DEFINER VIEW commerce_query.q_order_refunds AS SELECT id,order_id,refund_status,reason_code,requested_amount,requested_at,reviewed_at,completed_at FROM commerce.order_refunds;
GRANT SELECT ON commerce_query.q_order_refunds TO 'commerce_query'@'%';
GRANT SELECT (order_id,carrier,shipped_at,received_at) ON commerce.order_shipments TO 'commerce_view_definer'@'%';
CREATE OR REPLACE DEFINER='commerce_view_definer'@'%' SQL SECURITY DEFINER VIEW commerce_query.q_order_shipments AS SELECT order_id,carrier,shipped_at,received_at FROM commerce.order_shipments;
GRANT SELECT ON commerce_query.q_order_shipments TO 'commerce_query'@'%';
GRANT SELECT (id,sku_id,sequence_no,movement_type,stock_delta,reserved_delta,stock_before,stock_after,reserved_before,reserved_after,order_id,reason_code,occurred_at) ON commerce.inventory_movements TO 'commerce_view_definer'@'%';
CREATE OR REPLACE DEFINER='commerce_view_definer'@'%' SQL SECURITY DEFINER VIEW commerce_query.q_inventory_movements AS SELECT id,sku_id,sequence_no,movement_type,stock_delta,reserved_delta,stock_before,stock_after,reserved_before,reserved_after,order_id,reason_code,occurred_at FROM commerce.inventory_movements;
GRANT SELECT ON commerce_query.q_inventory_movements TO 'commerce_query'@'%';
-- 不向查询账号授予 commerce.*、写权限、FILE、PROCESS 或 CREATE 权限。
GRANT SELECT ON commerce_query.* TO 'commerce'@'%'; -- 应用核验视图元数据，不用于执行模型SQL
