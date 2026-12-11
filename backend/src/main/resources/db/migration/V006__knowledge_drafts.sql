ALTER TABLE analytics_rules
    ADD COLUMN dataset VARCHAR(40) NOT NULL DEFAULT 'ORDER_ITEMS',
    ADD COLUMN dimensions VARCHAR(100) NOT NULL DEFAULT 'DAY,SKU,CATEGORY',
    ADD COLUMN sku_filter BIGINT,
    ADD COLUMN category_filter BIGINT;

CREATE TABLE knowledge_drafts (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    source_version VARCHAR(40) NOT NULL,
    revision BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY (owner_id) REFERENCES accounts(id),
    FOREIGN KEY (source_version) REFERENCES analytics_releases(version)
) ENGINE=InnoDB;

CREATE TABLE knowledge_draft_rules (
    draft_id BIGINT NOT NULL,
    metric_id VARCHAR(60) NOT NULL,
    label VARCHAR(100) NOT NULL,
    event_type VARCHAR(20),
    time_field VARCHAR(60),
    value_field VARCHAR(60),
    aggregation VARCHAR(30),
    operation VARCHAR(20),
    left_metric VARCHAR(60),
    right_metric VARCHAR(60),
    dataset VARCHAR(40) NOT NULL,
    dimensions VARCHAR(100) NOT NULL,
    sku_filter BIGINT,
    category_filter BIGINT,
    PRIMARY KEY (draft_id, metric_id),
    FOREIGN KEY (draft_id) REFERENCES knowledge_drafts(id)
) ENGINE=InnoDB;

CREATE TABLE knowledge_release_entries (
    release_version VARCHAR(40) NOT NULL,
    entry_id VARCHAR(36) NOT NULL,
    knowledge_type VARCHAR(30) NOT NULL,
    title VARCHAR(120) NOT NULL,
    body TEXT NOT NULL,
    target_id VARCHAR(60) NOT NULL,
    expected_intent VARCHAR(30),
    PRIMARY KEY (release_version, entry_id),
    FOREIGN KEY (release_version) REFERENCES analytics_releases(version)
) ENGINE=InnoDB;

INSERT INTO knowledge_release_entries VALUES
('V1','00000000-0000-0000-0000-000000000001','METRIC_DEFINITION','实付金额','按支付成功时间汇总成交明细金额，退款单独计算。','paidAmount',NULL),
('V1','00000000-0000-0000-0000-000000000002','BUSINESS_ALIAS','付款金额','付款金额表示实付金额。','paidAmount',NULL),
('V1','00000000-0000-0000-0000-000000000003','QUESTION_EXAMPLE','最近七天实付多少','查询最近七天实付金额并按天展示。','paidAmount','QUERY'),
('V1','00000000-0000-0000-0000-000000000004','FIELD_DEFINITION','成交明细金额','使用下单时的单价乘数量，按原主分类归属。','LINE_AMOUNT',NULL);

CREATE TABLE knowledge_draft_entries (
    draft_id BIGINT NOT NULL,
    entry_id VARCHAR(36) NOT NULL,
    knowledge_type VARCHAR(30) NOT NULL,
    title VARCHAR(120) NOT NULL,
    body TEXT NOT NULL,
    target_id VARCHAR(60) NOT NULL,
    expected_intent VARCHAR(30),
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (draft_id, entry_id),
    FOREIGN KEY (draft_id) REFERENCES knowledge_drafts(id)
) ENGINE=InnoDB;

CREATE TABLE knowledge_builds (
    release_version VARCHAR(40) NOT NULL PRIMARY KEY,
    draft_id BIGINT NOT NULL,
    draft_revision BIGINT NOT NULL,
    requested_by BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL,
    model_id VARCHAR(100) NOT NULL,
    dimensions INT NOT NULL,
    collection_name VARCHAR(120) NOT NULL,
    attempts INT NOT NULL DEFAULT 0,
    indexed_count INT NOT NULL DEFAULT 0,
    error VARCHAR(1000),
    worker_token VARCHAR(36),
    lease_until TIMESTAMP(6),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    completed_at TIMESTAMP(6),
    UNIQUE (draft_id, draft_revision),
    FOREIGN KEY (draft_id) REFERENCES knowledge_drafts(id),
    FOREIGN KEY (requested_by) REFERENCES accounts(id),
    FOREIGN KEY (release_version) REFERENCES analytics_releases(version),
    CHECK (status IN ('QUEUED','BUILDING','INDEXED','FAILED'))
) ENGINE=InnoDB;
