-- 候选发布生效审计：记录激活时间、激活人和最近一次激活校验失败原因。
ALTER TABLE knowledge_builds
    ADD COLUMN activated_at TIMESTAMP(6) NULL,
    ADD COLUMN activated_by BIGINT NULL,
    ADD COLUMN activation_error VARCHAR(1000) NULL,
    ADD CONSTRAINT fk_knowledge_build_activated_by FOREIGN KEY (activated_by) REFERENCES accounts(id);
