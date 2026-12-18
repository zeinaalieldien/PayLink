ALTER TABLE payments
    ADD COLUMN request_hash CHAR(64) NULL AFTER idempotency_key;

ALTER TABLE payments
    DROP INDEX uk_payments_idempotency;

ALTER TABLE payments
    ADD CONSTRAINT uk_payments_customer_idempotency
    UNIQUE (customer_id, idempotency_key);
