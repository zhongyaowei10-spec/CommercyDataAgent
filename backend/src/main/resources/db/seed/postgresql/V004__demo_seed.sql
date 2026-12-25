SET LOCAL search_path = pg_catalog, commerce, knowledge, evaluation;

INSERT INTO accounts (id, username, password_hash, account_role) VALUES
(1, 'customer-a', '{bcrypt}$2b$12$PtX/GyvJZVdn47p.4rPe0.GXnZl76nqJKSWTuaPQB4WgMVV.0vVVq', 'CUSTOMER'),
(2, 'customer-b', '{bcrypt}$2b$12$PtX/GyvJZVdn47p.4rPe0.GXnZl76nqJKSWTuaPQB4WgMVV.0vVVq', 'CUSTOMER'),
(3, 'operator-a', '{bcrypt}$2b$12$PtX/GyvJZVdn47p.4rPe0.GXnZl76nqJKSWTuaPQB4WgMVV.0vVVq', 'OPERATOR'),
(4, 'operator-b', '{bcrypt}$2b$12$PtX/GyvJZVdn47p.4rPe0.GXnZl76nqJKSWTuaPQB4WgMVV.0vVVq', 'OPERATOR'),
(5, 'admin', '{bcrypt}$2b$12$PtX/GyvJZVdn47p.4rPe0.GXnZl76nqJKSWTuaPQB4WgMVV.0vVVq', 'ADMIN');

INSERT INTO categories (id,name,category_code) VALUES (1,'家居','CAT-1'),(2,'数码','CAT-2');

INSERT INTO products(id,product_code,name,category_id) VALUES (1,'PRODUCT-1','棉麻收纳篮',1),(2,'PRODUCT-2','桌面充电线',2);

INSERT INTO skus (id, category_id, sku_code, name, unit_price, stock_quantity,product_id,inventory_version,inventory_opened_at) VALUES
(1, 1, 'HOME-01', '棉麻收纳篮', 129.00,20,1,1,'2026-12-01T00:00:00Z'),
(2, 2, 'DIGITAL-01', '桌面充电线', 60.00,20,2,1,'2026-12-01T00:00:00Z');

INSERT INTO orders (id, order_number, customer_id, order_status, total_amount) VALUES
(1, 'DEMO-ORDER-A', 1, 'CLOSED', 129.00),
(2, 'DEMO-ORDER-B', 2, 'CLOSED', 60.00);


INSERT INTO commerce.customer_profiles(customer_id,customer_code) VALUES(1,'CUST-1'),(2,'CUST-2');
INSERT INTO commerce.order_status_history(order_id,sequence_no,to_status,event_kind,actor_type,idempotency_key)
SELECT id,1,order_status,'MIGRATION_SNAPSHOT','SYSTEM','seed-snapshot' FROM commerce.orders;
INSERT INTO commerce.inventory_movements(sku_id,sequence_no,movement_type,stock_delta,reserved_delta,stock_before,stock_after,reserved_before,reserved_after,source_type,source_id,idempotency_key,actor_type,occurred_at)
SELECT id,1,'OPENING',stock_quantity,0,0,stock_quantity,0,0,'SEED',id::text,'opening','SYSTEM',inventory_opened_at FROM commerce.skus;
SELECT setval(pg_get_serial_sequence('commerce.accounts','id'),(SELECT max(id) FROM commerce.accounts),true);
SELECT setval(pg_get_serial_sequence('commerce.categories','id'),(SELECT max(id) FROM commerce.categories),true);
SELECT setval(pg_get_serial_sequence('commerce.products','id'),(SELECT max(id) FROM commerce.products),true);
SELECT setval(pg_get_serial_sequence('commerce.skus','id'),(SELECT max(id) FROM commerce.skus),true);
SELECT setval(pg_get_serial_sequence('commerce.orders','id'),(SELECT max(id) FROM commerce.orders),true);
