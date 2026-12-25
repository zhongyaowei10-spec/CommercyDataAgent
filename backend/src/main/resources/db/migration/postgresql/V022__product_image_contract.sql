-- 商品图片模型收缩：仅在新代码及反向转换工具就绪后的维护窗口执行。
-- 不使用级联删除隐藏依赖；此阶段完成后旧应用无法在最终结构上启动。
SET LOCAL search_path = pg_catalog, commerce, knowledge, evaluation;

-- 收缩只验证新结构自身一致性；新应用写入不再同步旧表，旧表随后被删除。
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM commerce.products p
        WHERE p.primary_asset_id IS NOT NULL AND NOT EXISTS (
            SELECT 1 FROM commerce.media_assets a
            WHERE a.id = p.primary_asset_id AND a.product_id = p.id AND a.status = 'READY_BOUND')
    ) THEN
        RAISE EXCEPTION '收缩前主图与新归属不一致，请核对 V021 与只读验证';
    END IF;
    IF EXISTS (
        SELECT 1 FROM commerce.media_assets a
        WHERE a.product_id IS NOT NULL AND a.status <> 'READY_BOUND'
    ) THEN
        RAISE EXCEPTION '收缩前绑定资产状态矛盾，请核对资产生命周期';
    END IF;
END $$;

DROP TABLE commerce.product_media RESTRICT;
ALTER TABLE commerce.products DROP COLUMN image_url;
