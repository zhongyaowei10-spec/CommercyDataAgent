-- ASCII 账号与业务编码保留不区分大小写的唯一性，避免迁移后出现仅大小写不同的重复对象。
CREATE UNIQUE INDEX uq_account_username_folded ON commerce.accounts (lower(username));
CREATE UNIQUE INDEX uq_category_code_folded ON commerce.categories (lower(category_code));
CREATE UNIQUE INDEX uq_category_name_folded ON commerce.categories (lower(name));
CREATE UNIQUE INDEX uq_product_code_folded ON commerce.products (lower(product_code));
CREATE UNIQUE INDEX uq_sku_code_folded ON commerce.skus (lower(sku_code));
