ALTER TABLE notifications
    ADD COLUMN retry_count INT NOT NULL DEFAULT 0 AFTER attempt_count,
    ADD COLUMN max_retries INT NOT NULL DEFAULT 3 AFTER retry_count,
    ADD COLUMN delivered_at TIMESTAMP(6) NULL AFTER last_attempt_at,
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0 AFTER delivered_at;

UPDATE notifications
SET max_attempts = 4
WHERE max_attempts = 3;

UPDATE notifications
SET status = 'DELIVERED'
WHERE status = 'SENT';

UPDATE notifications
SET status = 'UNDELIVERED'
WHERE status = 'FAILED';

CREATE INDEX idx_notifications_pending_retry ON notifications (status, next_retry_at, created_at);

CREATE TABLE notification_attempts (
    attempt_id CHAR(36) NOT NULL PRIMARY KEY,
    notification_id CHAR(36) NOT NULL,
    attempt_number INT NOT NULL,
    is_retry BOOLEAN NOT NULL DEFAULT FALSE,
    outcome VARCHAR(30) NOT NULL,
    provider_message_id VARCHAR(120) NULL,
    error_message VARCHAR(500) NULL,
    attempted_at TIMESTAMP(6) NOT NULL,
    next_retry_at TIMESTAMP(6) NULL,
    CONSTRAINT fk_notification_attempts_notification
        FOREIGN KEY (notification_id) REFERENCES notifications (notification_id),
    CONSTRAINT uk_notification_attempts_num
        UNIQUE (notification_id, attempt_number)
);

CREATE INDEX idx_notification_attempts_notif
    ON notification_attempts (notification_id, attempt_number);
