-- 不重写旧迁移；新空间显式记录 PG 检索配置，不导入旧 Milvus 索引。
ALTER TABLE knowledge.knowledge_builds RENAME COLUMN collection_name TO space_id;
ALTER TABLE knowledge.knowledge_release_indexes RENAME COLUMN collection_name TO space_id;
ALTER TABLE knowledge.schema_release_indexes RENAME COLUMN collection_name TO space_id;
ALTER TABLE knowledge.knowledge_builds ADD COLUMN content_digest varchar(64);
ALTER TABLE knowledge.knowledge_release_indexes ADD COLUMN content_digest varchar(64);
UPDATE knowledge.knowledge_release_indexes SET status='FAILED';
UPDATE knowledge.schema_release_indexes SET status='FAILED';
CREATE TABLE knowledge.vector_spaces (
 space_id varchar(64) PRIMARY KEY,backend_version varchar(40) NOT NULL,model_id varchar(100) NOT NULL,
 dimensions integer NOT NULL CHECK(dimensions BETWEEN 1 AND 16000),metric varchar(20) NOT NULL CHECK(metric='COSINE'),
 algorithm varchar(20) NOT NULL CHECK(algorithm='EXACT'),config_digest varchar(64) NOT NULL,
 namespace varchar(80) NOT NULL,kind varchar(20) NOT NULL CHECK(kind IN ('BUSINESS','SCHEMA')),
 UNIQUE(space_id,namespace,kind,dimensions)
);
COMMENT ON TABLE knowledge.vector_spaces IS '不可变检索空间；身份含模型端点摘要、维度、度量、算法、namespace及配置摘要，不含凭据';
CREATE TABLE knowledge.vectors_64 (
 space_id varchar(64) NOT NULL,namespace varchar(80) NOT NULL,kind varchar(20) NOT NULL,
 dimensions integer NOT NULL DEFAULT 64 CHECK(dimensions=64),release_version varchar(100) NOT NULL,
 entry_id varchar(100) NOT NULL,knowledge_type varchar(40) NOT NULL,title text NOT NULL,body text NOT NULL,
 target_id varchar(200),content_digest varchar(64) NOT NULL,embedding knowledge.vector(64) NOT NULL,
 PRIMARY KEY(space_id,namespace,kind,release_version,entry_id),
 FOREIGN KEY(space_id,namespace,kind,dimensions) REFERENCES knowledge.vector_spaces(space_id,namespace,kind,dimensions),
 CHECK(knowledge.vector_norm(embedding)>0)
);
COMMENT ON TABLE knowledge.vectors_64 IS '64维精确余弦向量；无近似索引，按空间及版本过滤，稳定entryId打破距离并列';
CREATE TABLE knowledge.vectors_1536 (
 space_id varchar(64) NOT NULL,namespace varchar(80) NOT NULL,kind varchar(20) NOT NULL,
 dimensions integer NOT NULL DEFAULT 1536 CHECK(dimensions=1536),release_version varchar(100) NOT NULL,
 entry_id varchar(100) NOT NULL,knowledge_type varchar(40) NOT NULL,title text NOT NULL,body text NOT NULL,
 target_id varchar(200),content_digest varchar(64) NOT NULL,embedding knowledge.vector(1536) NOT NULL,
 PRIMARY KEY(space_id,namespace,kind,release_version,entry_id),
 FOREIGN KEY(space_id,namespace,kind,dimensions) REFERENCES knowledge.vector_spaces(space_id,namespace,kind,dimensions),
 CHECK(knowledge.vector_norm(embedding)>0)
);
COMMENT ON TABLE knowledge.vectors_1536 IS '1536维精确余弦向量；无近似索引，按空间及版本过滤，稳定entryId打破距离并列';
