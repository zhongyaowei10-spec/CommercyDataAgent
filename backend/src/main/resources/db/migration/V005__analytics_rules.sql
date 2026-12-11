CREATE TABLE analytics_fields (
    field_id VARCHAR(60) NOT NULL PRIMARY KEY,
    label VARCHAR(100) NOT NULL,
    data_type VARCHAR(20) NOT NULL,
    unit VARCHAR(20),
    description VARCHAR(300) NOT NULL
) ENGINE=InnoDB;

INSERT INTO analytics_fields VALUES
('LINE_AMOUNT', '成交明细金额', 'DECIMAL', '元', '下单快照单价乘数量，整单退款按相同明细拆分'),
('QUANTITY', '成交数量', 'INTEGER', '件', '订单明细快照数量'),
('ORDER_ID', '订单标识', 'IDENTIFIER', '笔', '在当前统计范围内去重'),
('EVENT_OCCURRED_AT', '成功事件时间', 'TIMESTAMP', NULL, '支付或退款成功时间，区间按北京时间解析'),
('ORDER_CREATED_AT', '下单时间', 'TIMESTAMP', NULL, '订单创建时间，历史未知值不归入具体日期'),
('SKU_ID', '成交商品', 'IDENTIFIER', NULL, '订单明细保存的 SKU 标识'),
('CATEGORY_ID', '成交主分类', 'IDENTIFIER', NULL, '订单明细快照的主分类标识'),
('PRODUCT_NAME', '成交商品名称', 'TEXT', NULL, '订单成交快照名称');

CREATE TABLE analytics_releases (
    version VARCHAR(40) NOT NULL PRIMARY KEY,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB;
INSERT INTO analytics_releases (version) VALUES ('V1');

CREATE TABLE analytics_active_release (
    singleton_id INT NOT NULL PRIMARY KEY CHECK (singleton_id = 1),
    release_version VARCHAR(40) NOT NULL,
    FOREIGN KEY (release_version) REFERENCES analytics_releases(version)
) ENGINE=InnoDB;
INSERT INTO analytics_active_release VALUES (1, 'V1');

CREATE TABLE analytics_rules (
    release_version VARCHAR(40) NOT NULL,
    metric_id VARCHAR(60) NOT NULL,
    label VARCHAR(100) NOT NULL,
    event_type VARCHAR(20),
    time_field VARCHAR(60),
    value_field VARCHAR(60),
    aggregation VARCHAR(30),
    operation VARCHAR(20),
    left_metric VARCHAR(60),
    right_metric VARCHAR(60),
    PRIMARY KEY (release_version, metric_id),
    FOREIGN KEY (release_version) REFERENCES analytics_releases(version),
    FOREIGN KEY (time_field) REFERENCES analytics_fields(field_id),
    FOREIGN KEY (value_field) REFERENCES analytics_fields(field_id)
) ENGINE=InnoDB;

INSERT INTO analytics_rules (release_version,metric_id,label,event_type,time_field,value_field,aggregation) VALUES
('V1','paidAmount','实付金额','PAYMENT','EVENT_OCCURRED_AT','LINE_AMOUNT','SUM'),
('V1','paidOrders','支付订单数','PAYMENT','EVENT_OCCURRED_AT','ORDER_ID','COUNT_DISTINCT'),
('V1','quantity','销量','PAYMENT','EVENT_OCCURRED_AT','QUANTITY','SUM'),
('V1','refundAmount','退款金额','REFUND','EVENT_OCCURRED_AT','LINE_AMOUNT','SUM');
