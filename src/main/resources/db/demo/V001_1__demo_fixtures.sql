INSERT INTO accounts (id, username, password_hash, account_role) VALUES
(1, 'customer-a', '{bcrypt}$2b$12$PtX/GyvJZVdn47p.4rPe0.GXnZl76nqJKSWTuaPQB4WgMVV.0vVVq', 'CUSTOMER'),
(2, 'customer-b', '{bcrypt}$2b$12$PtX/GyvJZVdn47p.4rPe0.GXnZl76nqJKSWTuaPQB4WgMVV.0vVVq', 'CUSTOMER'),
(3, 'operator-a', '{bcrypt}$2b$12$PtX/GyvJZVdn47p.4rPe0.GXnZl76nqJKSWTuaPQB4WgMVV.0vVVq', 'OPERATOR'),
(4, 'operator-b', '{bcrypt}$2b$12$PtX/GyvJZVdn47p.4rPe0.GXnZl76nqJKSWTuaPQB4WgMVV.0vVVq', 'OPERATOR'),
(5, 'admin', '{bcrypt}$2b$12$PtX/GyvJZVdn47p.4rPe0.GXnZl76nqJKSWTuaPQB4WgMVV.0vVVq', 'ADMIN');

INSERT INTO categories (id, name) VALUES (1, '家居'), (2, '数码');

INSERT INTO skus (id, category_id, sku_code, name, unit_price, stock_quantity) VALUES
(1, 1, 'HOME-01', '棉麻收纳篮', 129.00, 20),
(2, 2, 'DIGITAL-01', '桌面充电线', 60.00, 20);

INSERT INTO orders (id, order_number, customer_id, order_status, total_amount) VALUES
(1, 'DEMO-ORDER-A', 1, 'CLOSED', 129.00),
(2, 'DEMO-ORDER-B', 2, 'CLOSED', 60.00);
s