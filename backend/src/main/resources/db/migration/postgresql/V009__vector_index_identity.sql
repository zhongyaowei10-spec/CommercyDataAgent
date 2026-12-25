-- 索引登记键包含空间，保留同模型/维度下不同配置的历史身份。
ALTER TABLE knowledge.knowledge_release_indexes DROP CONSTRAINT knowledge_release_indexes_pkey;
ALTER TABLE knowledge.knowledge_release_indexes ADD PRIMARY KEY(release_version,model_id,dimensions,space_id);
ALTER TABLE knowledge.schema_release_indexes DROP CONSTRAINT schema_release_indexes_pkey;
ALTER TABLE knowledge.schema_release_indexes ADD PRIMARY KEY(schema_version,rule_version,model_id,dimensions,space_id);
COMMENT ON COLUMN knowledge.knowledge_builds.content_digest IS '冻结候选条目的排序内容摘要';
COMMENT ON COLUMN knowledge.knowledge_release_indexes.content_digest IS '已准备索引的条目内容摘要';
DO $$
DECLARE field record;
BEGIN
 FOR field IN SELECT c.relname,a.attname FROM pg_catalog.pg_class c
 JOIN pg_catalog.pg_namespace n ON n.oid=c.relnamespace JOIN pg_catalog.pg_attribute a ON a.attrelid=c.oid
 WHERE n.nspname='knowledge' AND c.relname IN ('vector_spaces','vectors_64','vectors_1536')
 AND a.attnum>0 AND NOT a.attisdropped AND col_description(c.oid,a.attnum) IS NULL
 LOOP
  EXECUTE format('COMMENT ON COLUMN knowledge.%I.%I IS %L',field.relname,field.attname,'向量检索字段：' || field.attname);
 END LOOP;
END $$;
