-- 冻结隔离事实指纹，恢复运行时不接受静默重新登记。
CREATE TABLE evaluation_baseline_bindings (
 baseline_id VARCHAR(100) PRIMARY KEY,
 manifest_hash CHAR(64) NOT NULL,
 data_hash CHAR(64) NOT NULL,
 source_hash CHAR(64) NOT NULL,
 registered_by VARCHAR(100) NOT NULL,
 registered_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB COMMENT='评测隔离基线注册';

CREATE TABLE evaluation_execution_links (
 run_id BIGINT NOT NULL,
 sample_id BIGINT NOT NULL,
 attempt_id BIGINT NOT NULL,
 baseline_id VARCHAR(100) NOT NULL,
 agent_run_id VARCHAR(100) NULL,
 conversation_id BIGINT NULL,
 turn_id BIGINT NULL,
 PRIMARY KEY(attempt_id),
 FOREIGN KEY(attempt_id,sample_id,run_id) REFERENCES evaluation_attempts(id,sample_id,run_id),
 FOREIGN KEY(baseline_id) REFERENCES evaluation_baseline_bindings(baseline_id)
) ENGINE=InnoDB COMMENT='跨隔离库的会话及审计关联';
