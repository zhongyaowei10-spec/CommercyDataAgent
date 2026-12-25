-- 受控演示商品图片：文件随镜像/运维脚本落到独立 media 卷，这里只登记可复用的稳定身份。
-- 重复初始化只跳过已存在键，不覆盖运营后续替换的图片或关联。
SET LOCAL search_path = pg_catalog, commerce, knowledge, evaluation;

INSERT INTO media_assets(provider, object_key, format, byte_size, width, height, sha256, status, uploaded_by)
SELECT 'LOCAL', 'HOME-01.png', 'PNG', 1802, 320, 240,
       '13882bdce531e561cdb08422a9f28340eb34bb76eec1a5b75918dabd13fd86fd', 'READY_BOUND', 5
WHERE EXISTS (SELECT 1 FROM accounts WHERE id = 5)
ON CONFLICT (object_key) DO NOTHING;

INSERT INTO media_assets(provider, object_key, format, byte_size, width, height, sha256, status, uploaded_by)
SELECT 'LOCAL', 'DIGITAL-01.png', 'PNG', 1781, 320, 240,
       '82b683bc7a2971995646d7eafaa2bb2437330d47d5dea9eb911380f035fbd27c', 'READY_BOUND', 5
WHERE EXISTS (SELECT 1 FROM accounts WHERE id = 5)
ON CONFLICT (object_key) DO NOTHING;

INSERT INTO product_media(product_id, asset_id, position, is_primary)
SELECT 1, id, 0, TRUE FROM media_assets WHERE object_key = 'HOME-01.png'
ON CONFLICT DO NOTHING;

INSERT INTO product_media(product_id, asset_id, position, is_primary)
SELECT 2, id, 0, TRUE FROM media_assets WHERE object_key = 'DIGITAL-01.png'
ON CONFLICT DO NOTHING;

UPDATE products SET image_url = '/api/media/' || (
    SELECT m.asset_id FROM product_media m WHERE m.product_id = products.id AND m.is_primary LIMIT 1)
WHERE id IN (1, 2) AND image_url IS NULL;

COMMENT ON TABLE commerce.media_assets IS '本地图片资产，身份稳定且与存储位置解耦；演示图片由 V014 幂等登记';
