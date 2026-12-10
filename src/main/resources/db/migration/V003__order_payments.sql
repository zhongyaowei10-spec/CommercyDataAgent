CREATE TABLE order_events (
    order_id BIGINT NOT NULL,
    event_type VARCHAR(20) NOT NULL,
    amount DECIMAL(12, 2) NOT NULL,
    occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (order_id, event_type),
    INDEX ix_order_events_type_time (event_type, occurred_at),
    FOREIGN KEY (order_id) REFERENCES orders(id) ON DELETE CASCADE,
    CHECK (event_type IN ('PAYMENT', 'REFUND') AND amount >= 0)
) ENGINE=InnoDB;
