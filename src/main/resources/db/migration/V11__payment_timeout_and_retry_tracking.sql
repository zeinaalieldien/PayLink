ALTER TABLE payments
    ADD COLUMN timed_out_at TIMESTAMP NULL AFTER failure_reason,
    ADD COLUMN retry_lease_until TIMESTAMP NULL AFTER next_retry_at,
    ADD COLUMN reconciliation_required BOOLEAN NOT NULL DEFAULT FALSE AFTER retry_lease_until,
    ADD COLUMN escalated_at TIMESTAMP NULL AFTER reconciliation_required;

CREATE INDEX idx_payments_unknown_retry_due
    ON payments (status, reconciliation_required, next_retry_at);
