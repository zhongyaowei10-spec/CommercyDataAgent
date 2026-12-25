\set ON_ERROR_STOP on
BEGIN;
SELECT 1 / CASE WHEN :dimensions BETWEEN 1 AND 16000 THEN 1 ELSE 0 END AS valid_dimension;
-- 维度由初始化 CLI 校验为整数；标识符再经 format(%I) 引用。
SELECT format($ddl$
CREATE TABLE IF NOT EXISTS knowledge.%I (
 space_id varchar(64) NOT NULL,namespace varchar(80) NOT NULL,kind varchar(20) NOT NULL,
 dimensions integer NOT NULL DEFAULT %s CHECK(dimensions=%s),release_version varchar(100) NOT NULL,
 entry_id varchar(100) NOT NULL,knowledge_type varchar(40) NOT NULL,title text NOT NULL,body text NOT NULL,
 target_id varchar(200),content_digest varchar(64) NOT NULL,embedding knowledge.vector(%s) NOT NULL,
 PRIMARY KEY(space_id,namespace,kind,release_version,entry_id),
 FOREIGN KEY(space_id,namespace,kind,dimensions) REFERENCES knowledge.vector_spaces(space_id,namespace,kind,dimensions),
 CHECK(knowledge.vector_norm(embedding)>0)
)$ddl$, 'vectors_' || :dimensions, :dimensions, :dimensions, :dimensions)
WHERE :dimensions BETWEEN 1 AND 16000
\gexec
SELECT format('COMMENT ON TABLE knowledge.%I IS %L', 'vectors_' || :dimensions, '按维度隔离的精确余弦向量表')
\gexec
SELECT format('COMMENT ON COLUMN knowledge.%I.%I IS %L', c.relname, a.attname, '向量检索字段：' || a.attname)
FROM pg_catalog.pg_attribute a JOIN pg_catalog.pg_class c ON c.oid=a.attrelid
JOIN pg_catalog.pg_namespace n ON n.oid=c.relnamespace
WHERE n.nspname='knowledge' AND c.relname='vectors_' || :dimensions AND a.attnum>0 AND NOT a.attisdropped
AND col_description(c.oid,a.attnum) IS NULL
\gexec
COMMIT;
