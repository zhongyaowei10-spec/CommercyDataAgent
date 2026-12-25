-- 商品图片模型扩展：把归属、排序、关联时间与主图迁入资产表与商品表。
-- 本阶段保留 product_media 与 products.image_url 供停写只读验证和回退，不删除旧列。
SET LOCAL search_path = pg_catalog, commerce, knowledge, evaluation;

ALTER TABLE commerce.products ADD COLUMN IF NOT EXISTS primary_asset_id BIGINT NULL;
ALTER TABLE commerce.media_assets
    ADD COLUMN IF NOT EXISTS product_id BIGINT NULL,
    ADD COLUMN IF NOT EXISTS position INTEGER NULL,
    ADD COLUMN IF NOT EXISTS bound_at TIMESTAMPTZ(6) NULL;

-- 以原 product_media 为权威逐条回填，保留 created_at 作为 bound_at。
UPDATE commerce.media_assets a
SET product_id = m.product_id,
    position = m.position,
    bound_at = m.created_at
FROM commerce.product_media m
WHERE a.id = m.asset_id;

UPDATE commerce.products p
SET primary_asset_id = m.asset_id
FROM commerce.product_media m
WHERE p.id = m.product_id AND m.is_primary;

ALTER TABLE commerce.media_assets
    ADD CONSTRAINT fk_media_asset_product FOREIGN KEY (product_id)
        REFERENCES commerce.products(id) ON DELETE RESTRICT,
    ADD CONSTRAINT uq_media_asset_product_position UNIQUE (product_id, position),
    ADD CONSTRAINT uq_media_asset_product_id UNIQUE (id, product_id),
    ADD CONSTRAINT ck_media_asset_binding CHECK (
        (product_id IS NULL AND position IS NULL AND bound_at IS NULL AND status <> 'READY_BOUND')
        OR (product_id IS NOT NULL AND position IS NOT NULL AND position BETWEEN 0 AND 9
            AND bound_at IS NOT NULL AND status = 'READY_BOUND')
    );

-- 复合外键保证主图确实归属本商品；可延迟以允许同一保存事务内先解绑再重绑。
ALTER TABLE commerce.products
    ADD CONSTRAINT fk_product_primary_asset FOREIGN KEY (primary_asset_id, id)
        REFERENCES commerce.media_assets(id, product_id)
        DEFERRABLE INITIALLY DEFERRED;

CREATE INDEX ix_media_asset_product_position ON commerce.media_assets (product_id, position);

COMMENT ON COLUMN commerce.products.primary_asset_id IS '主图唯一来源，通过复合外键约束归属本商品';
COMMENT ON COLUMN commerce.media_assets.product_id IS '绑定商品标识，未绑定为空';
COMMENT ON COLUMN commerce.media_assets.position IS '展示顺序 0–9，同商品唯一，未绑定为空';
COMMENT ON COLUMN commerce.media_assets.bound_at IS '原 product_media.created_at，与文件上传时间区分';
