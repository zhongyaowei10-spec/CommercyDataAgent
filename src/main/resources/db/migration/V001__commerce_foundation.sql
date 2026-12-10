CREATE TABLE accounts (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(60) NOT NULL UNIQUE,
    password_hash VARCHAR(200) NOT NULL,
    account_role VARCHAR(20) NOT NULL,
    CONSTRAINT ck_account_role CHECK (account_role IN ('CUSTOMER', 'OPERATOR', 'ADMIN'))
) ENGINE=InnoDB;

CREATE TABLE categories (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(100) NOT NULL UNIQUE
) ENGINE=InnoDB;

CREATE TABLE skus (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    category_id BIGINT NOT NULL,
    sku_code VARCHAR(40) NOT NULL UNIQUE,
    name VARCHAR(120) NOT NULL,
    unit_price DECIMAL(12, 2) NOT NULL,
    stock_quantity INT NOT NULL,
    reserved_quantity INT NOT NULL DEFAULT 0,
    CONSTRAINT fk_sku_category FOREIGN KEY (category_id) REFERENCES categories(id),
    CONSTRAINT ck_sku_price CHECK (unit_price >= 0),
    CONSTRAINT ck_sku_stock CHECK (stock_quantity >= reserved_quantity AND reserved_quantity >= 0)
) ENGINE=InnoDB;

CREATE TABLE orders (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    order_number VARCHAR(50) NOT NULL UNIQUE,
    customer_id BIGINT NOT NULL,
    order_status VARCHAR(30) NOT NULL,
    total_amount DECIMAL(12, 2) NOT NULL,
    CONSTRAINT fk_order_customer FOREIGN KEY (customer_id) REFERENCES accounts(id),
    CONSTRAINT ck_order_total CHECK (total_amount >= 0)
) ENGINE=InnoDB;
