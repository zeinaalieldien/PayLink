CREATE TABLE processed_broker_events (
    consumer_name VARCHAR(60) NOT NULL,
    event_id VARCHAR(100) NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    reference_key VARCHAR(120) NULL,
    processed_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (consumer_name, event_id)
);

CREATE INDEX idx_processed_broker_events_ref ON processed_broker_events (reference_key);
