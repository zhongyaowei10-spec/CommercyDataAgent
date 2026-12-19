-- 独立评测表增量迁移，不修改商城或历史问数表。

-- 复合外键防止跨版本、跨任务混入样本、证据和成绩，历史引用默认 RESTRICT。

CREATE TABLE evaluation_datasets (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    name VARCHAR(120) NOT NULL,
    created_by VARCHAR(100) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB COMMENT='评测集目录';

CREATE TABLE evaluation_dataset_versions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    dataset_id BIGINT NOT NULL,
    version_no INT NOT NULL,
    source_version_id BIGINT NULL,
    status VARCHAR(20) NOT NULL,
    rule_version VARCHAR(100) NOT NULL,
    content_hash CHAR(64) NOT NULL,
    change_reason VARCHAR(1000) NOT NULL,
    reviewed_by VARCHAR(100) NULL,
    reviewed_at TIMESTAMP(6) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    UNIQUE KEY uq_eval_version (dataset_id, version_no),
    UNIQUE KEY uq_eval_version_owner (id, dataset_id),
    FOREIGN KEY (dataset_id) REFERENCES evaluation_datasets(id),
    FOREIGN KEY (source_version_id, dataset_id) REFERENCES evaluation_dataset_versions(id, dataset_id),
    CHECK (version_no > 0),
    CHECK (status IN ('DRAFT','PUBLISHED')),
    CHECK (status <> 'PUBLISHED' OR (reviewed_by IS NOT NULL AND reviewed_at IS NOT NULL))
) ENGINE=InnoDB COMMENT='审核后的标准版本';

CREATE TABLE evaluation_cases (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    dataset_version_id BIGINT NOT NULL,
    case_key VARCHAR(100) NOT NULL,
    question TEXT NOT NULL,
    expected_behavior VARCHAR(30) NOT NULL,
    split VARCHAR(20) NOT NULL,
    definition_json JSON NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    UNIQUE KEY uq_eval_case (dataset_version_id, case_key),
    UNIQUE KEY uq_eval_case_version (id, dataset_version_id),
    FOREIGN KEY (dataset_version_id) REFERENCES evaluation_dataset_versions(id),
    CHECK (split IN ('DEVELOPMENT','VALIDATION','HOLDOUT')),
    CHECK (JSON_TYPE(definition_json) = 'OBJECT')
) ENGINE=InnoDB COMMENT='版本内稳定样本';

CREATE TABLE evaluation_runs (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    dataset_version_id BIGINT NOT NULL,
    mode VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    quality_status VARCHAR(20) NOT NULL,
    baseline_id VARCHAR(100) NOT NULL,
    baseline_hash CHAR(64) NOT NULL,
    as_of TIMESTAMP(6) NOT NULL,
    config_json JSON NOT NULL,
    requested_by VARCHAR(100) NOT NULL,
    claim_token VARCHAR(100) NULL,
    lease_until TIMESTAMP(6) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    UNIQUE KEY uq_eval_run_version (id, dataset_version_id),
    FOREIGN KEY (dataset_version_id) REFERENCES evaluation_dataset_versions(id),
    CHECK (mode IN ('RETRIEVAL_ONLY','FULL_AGENT')),
    CHECK (status IN ('QUEUED','RUNNING','COMPLETED','FAILED','CANCELLED','INTERRUPTED')),
    CHECK (quality_status IN ('PASS','FAIL','INCOMPLETE')),
    CHECK (JSON_TYPE(config_json) = 'OBJECT'),
    INDEX ix_eval_run_status (status, lease_until, id)
) ENGINE=InnoDB COMMENT='固定配置评测任务';

CREATE TABLE evaluation_run_samples (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    run_id BIGINT NOT NULL,
    dataset_version_id BIGINT NOT NULL,
    case_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    UNIQUE KEY uq_eval_sample (run_id, case_id),
    UNIQUE KEY uq_eval_sample_run (id, run_id),
    FOREIGN KEY (run_id, dataset_version_id) REFERENCES evaluation_runs(id, dataset_version_id),
    FOREIGN KEY (case_id, dataset_version_id) REFERENCES evaluation_cases(id, dataset_version_id),
    CHECK (status IN ('PENDING','RUNNING','COMPLETED','ERROR','CANCELLED','INTERRUPTED'))
) ENGINE=InnoDB COMMENT='任务样本进度';

CREATE TABLE evaluation_attempts (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    run_id BIGINT NOT NULL,
    sample_id BIGINT NOT NULL,
    kind VARCHAR(20) NOT NULL,
    attempt_no INT NOT NULL,
    status VARCHAR(20) NOT NULL,
    snapshot_json JSON NOT NULL,
    error_code VARCHAR(60) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    UNIQUE KEY uq_eval_attempt (run_id, sample_id, kind, attempt_no),
    UNIQUE KEY uq_eval_attempt_sample (id, sample_id, run_id),
    FOREIGN KEY (sample_id, run_id) REFERENCES evaluation_run_samples(id, run_id),
    CHECK (kind IN ('EXECUTION','SCORING')),
    CHECK (attempt_no > 0),
    CHECK (status IN ('PENDING','RUNNING','COMPLETED','ERROR','CANCELLED','INTERRUPTED')),
    CHECK (JSON_TYPE(snapshot_json) = 'OBJECT')
) ENGINE=InnoDB COMMENT='执行与评分独立尝试';

CREATE TABLE evaluation_retrieval_records (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    run_id BIGINT NOT NULL,
    sample_id BIGINT NOT NULL,
    attempt_id BIGINT NOT NULL,
    sequence_no INT NOT NULL,
    phase VARCHAR(30) NOT NULL,
    source VARCHAR(30) NOT NULL,
    requested_k INT NOT NULL,
    evidence_json JSON NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    UNIQUE KEY uq_eval_retrieval (attempt_id, sequence_no),
    FOREIGN KEY (attempt_id, sample_id, run_id) REFERENCES evaluation_attempts(id, sample_id, run_id),
    CHECK (sequence_no > 0 AND requested_k > 0),
    CHECK (JSON_TYPE(evidence_json) = 'OBJECT')
) ENGINE=InnoDB COMMENT='评测专用检索证据';

CREATE TABLE evaluation_scores (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    run_id BIGINT NOT NULL,
    sample_id BIGINT NOT NULL,
    attempt_id BIGINT NOT NULL,
    metric_id VARCHAR(100) NOT NULL,
    metric_version VARCHAR(40) NOT NULL,
    status VARCHAR(20) NOT NULL,
    score DECIMAL(16,12) NULL,
    reason VARCHAR(60) NOT NULL,
    details_json JSON NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    UNIQUE KEY uq_eval_score (run_id, sample_id, metric_id, metric_version, attempt_id),
    FOREIGN KEY (attempt_id, sample_id, run_id) REFERENCES evaluation_attempts(id, sample_id, run_id),
    CHECK (status IN ('SUCCESS','NOT_APPLICABLE','ERROR')),
    CHECK ((status = 'SUCCESS' AND score IS NOT NULL AND score >= 0 AND score <= 1) OR (status <> 'SUCCESS' AND score IS NULL)),
    CHECK (JSON_TYPE(details_json) = 'OBJECT')
) ENGINE=InnoDB COMMENT='单次评分及适用性';
