-- 商品图片迁移基线夹具（旧结构 V012/V014/V020）：正常关系、多图非连续位置、无图与冗余 URL 差异。
-- :shaNNNN 由测试以实际媒体文件 SHA-256 替换；不得作为生产迁移执行。
SET LOCAL search_path = pg_catalog, commerce, knowledge, evaluation;

INSERT INTO products (id, product_code, name, category_id, status, revision, image_url) VALUES
    (1001, 'IMG-MULTI', '三图商品', 1, 'ACTIVE', 8, '/api/media/2002'),
    (1002, 'IMG-EMPTY', '无图商品', 1, 'ACTIVE', 1, NULL),
    (1003, 'IMG-URLDIFF', '冗余地址商品', 2, 'ACTIVE', 3, '/api/media/9999');

INSERT INTO media_assets (id, object_key, format, byte_size, width, height, sha256, status, uploaded_by) VALUES
    (2001, 'fixture/2001.png', 'PNG', 16, 2, 2, ':sha2001', 'READY_BOUND', 3),
    (2002, 'fixture/2002.png', 'PNG', 16, 2, 2, ':sha2002', 'READY_BOUND', 3),
    (2003, 'fixture/2003.png', 'PNG', 16, 2, 2, ':sha2003', 'READY_BOUND', 3),
    (2005, 'fixture/2005.png', 'PNG', 16, 2, 2, ':sha2005', 'READY_BOUND', 3),
    (2006, 'fixture/2006.png', 'PNG', 16, 2, 2, ':sha2006', 'READY_UNBOUND', 3),
    (2007, 'fixture/2007.png', 'PNG', 16, 2, 2, ':sha2007', 'UPLOAD_FAILED', 3),
    (2008, 'fixture/2008.png', 'PNG', 16, 2, 2, ':sha2008', 'DELETED', 3);

INSERT INTO product_media (product_id, asset_id, position, is_primary, created_at) VALUES
    (1001, 2001, 0, FALSE, TIMESTAMPTZ '2026-12-01 00:00:00+00'),
    (1001, 2002, 3, TRUE,  TIMESTAMPTZ '2026-12-02 00:00:00+00'),
    (1001, 2003, 7, FALSE, TIMESTAMPTZ '2026-12-03 00:00:00+00'),
    (1003, 2005, 0, TRUE,  TIMESTAMPTZ '2026-12-04 00:00:00+00');

INSERT INTO orders (id, order_number, customer_id, order_status, total_amount, created_at) VALUES
    (9001, 'IMG-FIXTURE-ORDER', 1, 'PAID', 129.00, TIMESTAMPTZ '2026-12-05 00:00:00+00');
INSERT INTO order_items (order_id, sku_id, sku_code, product_id, product_code, product_name,
                         category_id, category_name, unit_price, quantity)
VALUES (9001, 1, 'HOME-01', 1001, 'IMG-MULTI', '三图商品', 1, '家居', 129.00, 1);
