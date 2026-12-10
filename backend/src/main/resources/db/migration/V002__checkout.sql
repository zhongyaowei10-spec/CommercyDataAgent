ALTER TABLE orders
    ADD COLUMN created_at TIMESTAMP(6),
    ADD COLUMN recipient VARCHAR(100),
    ADD COLUMN phone VARCHAR(32),
    ADD COLUMN street VARCHAR(255),
    ADD INDEX ix_order_customer_id (customer_id, id);

CREATE TABLE order_items (
    order_id BIGINT NOT NULL,
    sku_id BIGINT NOT NULL,
    sku_code VARCHAR(40) NOT NULL,
    product_name VARCHAR(120) NOT NULL,
    category_id BIGINT NOT NULL,
    category_name VARCHAR(100) NOT NULL,
    unit_price DECIMAL(12, 2) NOT NULL,
    quantity INT NOT NULL,
    PRIMARY KEY (order_id, sku_id),
    FOREIGN KEY (order_id) REFERENCES orders(id) ON DELETE CASCADE,
    FOREIGN KEY (sku_id) REFERENCES skus(id),
    CHECK (unit_price >= 0 AND quantity > 0)
) ENGINE=InnoDB;
