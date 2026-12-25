-- 新目录版本记录 database/schema 的不同含义，不重写早期目录快照。
ALTER TABLE knowledge.schema_releases ADD COLUMN database_name varchar(63) NOT NULL DEFAULT current_database();
ALTER TABLE knowledge.schema_releases ADD COLUMN dialect varchar(30) NOT NULL DEFAULT 'POSTGRESQL';
COMMENT ON COLUMN knowledge.schema_releases.database_name IS '目录所属数据库，与授权schema分离';
COMMENT ON COLUMN knowledge.schema_releases.dialect IS '服务端固定的SQL方言';
INSERT INTO knowledge.schema_releases(version,migration_version,view_digest,status,query_contract_version,published_at)
VALUES('PG-S1','PG-006','pending','PUBLISHED','PG-SQL-1',CURRENT_TIMESTAMP);
INSERT INTO knowledge.schema_tables SELECT 'PG-S1',table_id,physical_schema,physical_table,business_domain,description,primary_columns
FROM knowledge.schema_tables WHERE version='S1';
INSERT INTO knowledge.schema_columns(version,table_id,column_id,physical_column,data_type,nullable,unit,description,sensitivity)
SELECT 'PG-S1',t.table_id,a.attname,a.attname,pg_catalog.format_type(a.atttypid,a.atttypmod),NOT a.attnotnull,
CASE WHEN a.attname IN ('amount','total_amount','unit_price','requested_amount') THEN '元' ELSE NULL END,
concat(t.physical_table,'.',a.attname),'BUSINESS'
FROM knowledge.schema_tables t JOIN pg_catalog.pg_namespace n ON n.nspname=t.physical_schema
JOIN pg_catalog.pg_class c ON c.relnamespace=n.oid AND c.relname=t.physical_table AND c.relkind='v'
JOIN pg_catalog.pg_attribute a ON a.attrelid=c.oid AND a.attnum>0 AND NOT a.attisdropped
WHERE t.version='PG-S1';
INSERT INTO knowledge.schema_relations SELECT 'PG-S1',relation_id,source_table,target_table,source_columns,target_columns,cardinality,description
FROM knowledge.schema_relations WHERE version='S1';
UPDATE knowledge.schema_releases SET view_digest=(SELECT encode(sha256(convert_to(string_agg(table_id||':'||physical_column||':'||data_type,'|' ORDER BY table_id,physical_column),'UTF8')),'hex')
FROM knowledge.schema_columns WHERE version='PG-S1') WHERE version='PG-S1';
UPDATE knowledge.schema_release_bindings SET schema_release_version='PG-S1' WHERE release_version='V1';
