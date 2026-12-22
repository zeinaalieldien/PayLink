ALTER TABLE users
    ADD COLUMN fraud_blocked_until TIMESTAMP NULL;

CREATE TABLE payment_attempts (
    attempt_id CHAR(36) NOT NULL PRIMARY KEY,
    customer_id CHAR(36) NOT NULL,
    idempotency_key VARCHAR(120) NOT NULL,
    attempted_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uk_payment_attempt_customer_key
        UNIQUE (customer_id, idempotency_key),

    CONSTRAINT fk_payment_attempt_customer
        FOREIGN KEY (customer_id) REFERENCES users (user_id)
);

CREATE INDEX idx_payment_attempt_customer_time
    ON payment_attempts (customer_id, attempted_at);