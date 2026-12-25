-- 预览条目只是下单瞬间的历史快照引用，结算成功后购物车条目会被精确移除，
-- 因此不能对 cart_items 保留实时外键；保留 cart_item_id 与 revision 供核对。
SET LOCAL search_path = pg_catalog, commerce, knowledge, evaluation;

ALTER TABLE commerce.checkout_preview_items DROP CONSTRAINT fk_preview_item_cart;

COMMENT ON COLUMN commerce.checkout_preview_items.cart_item_id IS '下单时冻结的购物车条目标识，仅为历史快照引用';
