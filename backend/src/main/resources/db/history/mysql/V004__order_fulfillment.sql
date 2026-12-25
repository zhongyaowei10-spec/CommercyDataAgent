CREATE TABLE order_shipments (
    order_id BIGINT NOT NULL PRIMARY KEY,
    carrier VARCHAR(80) NOT NULL,
    tracking_number VARCHAR(80) NOT NULL,
    shipped_by BIGINT NOT NULL,
    shipped_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    FOREIGN KEY (order_id) REFERENCES orders(id) ON DELETE CASCADE,
    FOREIGN KEY (shipped_by) REFERENCES accounts(id)
) ENGINE=InnoDB;

CREATE TABLE order_refunds (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    order_id BIGINT NOT NULL,
    reason VARCHAR(500) NOT NULL,
    refund_status VARCHAR(20) NOT NULL,
    requested_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    reviewed_by BIGINT,
    review_reason VARCHAR(500),
    reviewed_at TIMESTAMP(6),
    active_order_id BIGINT GENERATED ALWAYS AS (
        CASE WHEN refund_status IN ('REQUESTED', 'APPROVED') THEN order_id END
    ) VIRTUAL,
    UNIQUE (active_order_id),
    INDEX ix_refund_order_id (order_id, id),
    FOREIGN KEY (order_id) REFERENCES orders(id) ON DELETE CASCADE,
    FOREIGN KEY (reviewed_by) REFERENCES accounts(id),
    CHECK (refund_status IN ('REQUESTED', 'APPROVED', 'REJECTED', 'REFUNDED'))
) ENGINE=InnoDB;
