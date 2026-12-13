-- 普通聊天不读取知识版本；非空业务版本继续受原外键约束。
ALTER TABLE agent_turns MODIFY COLUMN release_version VARCHAR(40) NULL COMMENT '业务规则版本，普通聊天为空';
