CREATE TABLE agent_conversations (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    initial_json JSON NOT NULL,
    confirmed_json JSON NOT NULL,
    draft_json JSON,
    pending_json JSON NOT NULL,
    run_token VARCHAR(36),
    lease_until TIMESTAMP(6),
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX idx_agent_owner (owner_id, id),
    FOREIGN KEY (owner_id) REFERENCES accounts(id)
) ENGINE=InnoDB;

CREATE TABLE agent_turns (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    conversation_id BIGINT NOT NULL,
    run_id VARCHAR(36) NOT NULL UNIQUE,
    retry_of BIGINT UNIQUE,
    question VARCHAR(1000) NOT NULL,
    release_version VARCHAR(40) NOT NULL,
    status VARCHAR(30) NOT NULL,
    duration_ms BIGINT NOT NULL,
    snapshot_json JSON NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    INDEX idx_agent_turns (conversation_id, id),
    FOREIGN KEY (conversation_id) REFERENCES agent_conversations(id),
    FOREIGN KEY (retry_of) REFERENCES agent_turns(id),
    FOREIGN KEY (release_version) REFERENCES analytics_releases(version)
) ENGINE=InnoDB;

-- 初始生效版没有候选草稿；索引身份独立记录，重启后仍可按版本/模型取用。
CREATE TABLE knowledge_release_indexes (
    release_version VARCHAR(40) NOT NULL,
    model_id VARCHAR(100) NOT NULL,
    dimensions INT NOT NULL,
    collection_name VARCHAR(120) NOT NULL,
    status VARCHAR(20) NOT NULL,
    PRIMARY KEY (release_version, model_id, dimensions),
    FOREIGN KEY (release_version) REFERENCES analytics_releases(version)
) ENGINE=InnoDB;

INSERT INTO knowledge_release_entries VALUES
('V1','00000000-0000-0000-0000-000000000005','METRIC_DEFINITION','退款金额','汇总退款成功事件，退款不回写实付金额。','refundAmount',NULL),
('V1','00000000-0000-0000-0000-000000000006','FIELD_DEFINITION','成功事件时间','按规则事件类型采用支付成功或退款成功的时间，按北京时间半开区间归属。','EVENT_OCCURRED_AT',NULL),
('V1','00000000-0000-0000-0000-000000000007','BUSINESS_ALIAS','实付','支付成功的成交金额。','paidAmount',NULL),
('V1','00000000-0000-0000-0000-000000000008','BUSINESS_ALIAS','销量','成交商品数量。','quantity',NULL),
('V1','00000000-0000-0000-0000-000000000009','BUSINESS_ALIAS','支付订单数','统计范围内支付订单去重数。','paidOrders',NULL);
