-- 仅 demo profile：版本在 V019 后，避免与结构迁移 V015 重号；保留运营自有图片。
-- 先通过 seed-demo-media.ps1 装入文件，再运行 Flyway；文件和数据库应配套备份。
SET LOCAL search_path = pg_catalog, commerce, knowledge, evaluation;

DO $$
DECLARE
    photo RECORD;
    target_product BIGINT;
    previous_asset BIGINT;
    photo_asset BIGINT;
    uploader BIGINT;
BEGIN
    SELECT id INTO uploader FROM accounts WHERE account_role = 'ADMIN' ORDER BY id LIMIT 1;
    IF uploader IS NULL THEN
        RETURN;
    END IF;

    FOR photo IN SELECT * FROM (VALUES
        ('PRODUCT-1', 'CAT-1', 'HOME-01.png',
         '13882bdce531e561cdb08422a9f28340eb34bb76eec1a5b75918dabd13fd86fd',
         'storage-basket.jpg', 83556, 960, 1440,
         '59252921b1bed88dd5d2a08bc3a11709698b556f9e28b40d4d7104bf37c85a89'),
        ('PRODUCT-2', 'CAT-2', 'DIGITAL-01.png',
         '82b683bc7a2971995646d7eafaa2bb2437330d47d5dea9eb911380f035fbd27c',
         'usb-cable.jpg', 27551, 960, 641,
         'bb1772fbc51b68ac5a6cddca8e04311dde0c27993eb6b2ffa33e6b895aa1daeb')
    ) AS images(product_code, category_code, old_key, old_sha256, object_key, byte_size, width, height, sha256)
    LOOP
        target_product := NULL;
        previous_asset := NULL;
        -- 与运营保存共用商品锁；已改分类或主图的商品不属于本次演示升级目标。
        SELECT p.id INTO target_product
        FROM products p JOIN categories c ON c.id = p.category_id
        WHERE p.product_code = photo.product_code AND c.category_code = photo.category_code
        FOR UPDATE OF p;
        IF target_product IS NULL THEN
            CONTINUE;
        END IF;
        SELECT a.id INTO previous_asset
        FROM product_media m JOIN media_assets a ON a.id = m.asset_id
        WHERE m.product_id = target_product AND m.is_primary
          AND a.object_key = photo.old_key AND a.sha256 = photo.old_sha256
          AND a.status = 'READY_BOUND'
        FOR UPDATE OF a;
        IF previous_asset IS NULL THEN
            CONTINUE;
        END IF;

        INSERT INTO media_assets(provider, object_key, format, byte_size, width, height, sha256, status, uploaded_by)
        VALUES ('LOCAL', photo.object_key, 'JPEG', photo.byte_size, photo.width, photo.height,
                photo.sha256, 'READY_UNBOUND', uploader)
        ON CONFLICT (object_key) DO NOTHING;

        SELECT id INTO photo_asset FROM media_assets
        WHERE object_key = photo.object_key AND sha256 = photo.sha256
          AND status = 'READY_UNBOUND' AND format = 'JPEG'
          AND byte_size = photo.byte_size AND width = photo.width AND height = photo.height
        FOR UPDATE;
        IF photo_asset IS NULL OR EXISTS (SELECT 1 FROM product_media WHERE asset_id = photo_asset) THEN
            RAISE EXCEPTION '演示图片资产冲突：%，请核对后重试', photo.object_key;
        END IF;

        UPDATE product_media SET asset_id = photo_asset
        WHERE product_id = target_product AND asset_id = previous_asset;
        UPDATE products SET image_url = '/api/media/' || photo_asset, revision = revision + 1,
                            updated_at = CURRENT_TIMESTAMP(6)
        WHERE id = target_product;
        UPDATE media_assets SET status = 'READY_BOUND', updated_at = CURRENT_TIMESTAMP(6)
        WHERE id = photo_asset;
        UPDATE media_assets SET status = 'READY_UNBOUND', updated_at = CURRENT_TIMESTAMP(6)
        WHERE id = previous_asset AND NOT EXISTS (SELECT 1 FROM product_media WHERE asset_id = previous_asset);
    END LOOP;
END $$;
