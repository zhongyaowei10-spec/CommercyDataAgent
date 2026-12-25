-- 商品图片迁移异常夹具：非空图集缺主图、已绑定资产无关联、文件缺失由测试媒体目录触发。
SET LOCAL search_path = pg_catalog, commerce, knowledge, evaluation;

INSERT INTO products (id, product_code, name, category_id, status, revision, image_url)
VALUES (1004, 'IMG-NOPRIMARY', '缺主图商品', 1, 'ACTIVE', 2, NULL);

INSERT INTO media_assets (id, object_key, format, byte_size, width, height, sha256, status, uploaded_by) VALUES
    (2009, 'fixture/2009.png', 'PNG', 16, 2, 2, ':sha2009', 'READY_BOUND', 3),
    (2010, 'fixture/2010.png', 'PNG', 16, 2, 2, ':sha2010', 'READY_BOUND', 3);

INSERT INTO product_media (product_id, asset_id, position, is_primary, created_at)
VALUES (1004, 2009, 0, FALSE, TIMESTAMPTZ '2026-12-06 00:00:00+00');
