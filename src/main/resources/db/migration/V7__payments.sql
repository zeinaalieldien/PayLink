CREATE TABLE payments (
    payment_id CHAR(36) NOT NULL PRIMARY KEY,
    payment_reference VARCHAR(100) NOT NULL,
    customer_id CHAR(36) NOT NULL,
    wallet_id CHAR(36) NULL,
    biller_id CHAR(36) NOT NULL,
    service_id CHAR(36) NOT NULL,
    amount DECIMAL(19, 2) NOT NULL,
    fee_amount DECIMAL(19, 2) NOT NULL DEFAULT 0.00,
    total_amount DECIMAL(19, 2) NOT NULL,
    status VARCHAR(30) NOT NULL,
    idempotency_key VARCHAR(120) NOT NULL,
    biller_reference VARCHAR(120) NULL,
    failure_reason VARCHAR(500) NULL,
    funds_held BOOLEAN NOT NULL DEFAULT FALSE,
    hold_transaction_id CHAR(36) NULL,
    settle_transaction_id CHAR(36) NULL,
    release_transaction_id CHAR(36) NULL,
    refund_transaction_id CHAR(36) NULL,
    retry_count INT NOT NULL DEFAULT 0,
    last_retry_at TIMESTAMP NULL,
    next_retry_at TIMESTAMP NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT uk_payments_reference UNIQUE (payment_reference),
    CONSTRAINT uk_payments_idempotency UNIQUE (idempotency_key),
    CONSTRAINT fk_payments_customer FOREIGN KEY (customer_id) REFERENCES users (user_id),
    CONSTRAINT fk_payments_wallet FOREIGN KEY (wallet_id) REFERENCES wallets (wallet_id),
    CONSTRAINT fk_payments_biller FOREIGN KEY (biller_id) REFERENCES billers (biller_id),
    CONSTRAINT fk_payments_service FOREIGN KEY (service_id) REFERENCES biller_services (service_id),
    CONSTRAINT chk_payments_amounts CHECK (
        amount > 0.00 AND fee_amount >= 0.00 AND total_amount = amount + fee_amount
    ),
    CONSTRAINT chk_payments_retry_count CHECK (retry_count >= 0)
);

CREATE INDEX idx_payments_customer_created ON payments (customer_id, created_at);
CREATE INDEX idx_payments_status_retry ON payments (status, next_retry_at);
CREATE INDEX idx_payments_biller_service ON payments (biller_id, service_id);

CREATE TABLE payment_status_history (
    history_id CHAR(36) NOT NULL PRIMARY KEY,
    payment_id CHAR(36) NOT NULL,
    old_status VARCHAR(30) NULL,
    new_status VARCHAR(30) NOT NULL,
    reason VARCHAR(500) NULL,
    actor_user_id CHAR(36) NULL,
    correlation_id VARCHAR(64) NULL,
    changed_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_payment_history_payment FOREIGN KEY (payment_id) REFERENCES payments (payment_id),
    CONSTRAINT fk_payment_history_actor FOREIGN KEY (actor_user_id) REFERENCES users (user_id)
);

CREATE INDEX idx_payment_history_payment ON payment_status_history (payment_id, changed_at);
