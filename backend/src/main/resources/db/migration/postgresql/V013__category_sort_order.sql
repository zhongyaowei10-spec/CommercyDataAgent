-- 分类展示顺序；既有演示分类按原 ID 顺序初始化，不改写历史数据语义。
SET LOCAL search_path = pg_catalog, commerce, knowledge, evaluation;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = 'commerce' AND table_name = 'categories' AND column_name = 'sort_order') THEN
        RAISE EXCEPTION 'categories.sort_order 已存在，请先核对已有迁移再继续执行 V013';
    END IF;
END $$;

ALTER TABLE commerce.categories ADD COLUMN sort_order INTEGER NOT NULL DEFAULT 0;

UPDATE commerce.categories SET sort_order = id * 10 WHERE sort_order = 0;

COMMENT ON COLUMN commerce.categories.sort_order IS '分类展示顺序，数值越小越靠前，相同按 ID';

CREATE INDEX ix_categories_order ON commerce.categories (sort_order, id);
