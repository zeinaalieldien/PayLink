CREATE TABLE notifications (
    notification_id CHAR(36) NOT NULL PRIMARY KEY,
    payment_reference VARCHAR(100) NOT NULL,
    customer_id CHAR(36) NOT NULL,
    channel VARCHAR(20) NOT NULL,
    notification_type VARCHAR(30) NOT NULL,
    template_code VARCHAR(60) NOT NULL,
    recipient VARCHAR(200) NOT NULL,
    subject VARCHAR(200) NULL,
    message_body TEXT NOT NULL,
    status VARCHAR(20) NOT NULL,
    attempt_count INT NOT NULL DEFAULT 0,
    max_attempts INT NOT NULL DEFAULT 3,
    provider_message_id VARCHAR(120) NULL,
    last_error VARCHAR(500) NULL,
    next_retry_at TIMESTAMP(6) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    last_attempt_at TIMESTAMP(6) NULL,
    CONSTRAINT fk_notifications_customer FOREIGN KEY (customer_id) REFERENCES users (user_id),
    CONSTRAINT uk_notifications_ref_type_channel UNIQUE (payment_reference, notification_type, channel)
);

CREATE INDEX idx_notifications_customer_created ON notifications (customer_id, created_at);
CREATE INDEX idx_notifications_payment_ref ON notifications (payment_reference);
CREATE INDEX idx_notifications_retry_due ON notifications (status, next_retry_at);
