CREATE TABLE settlement_files (
    file_id CHAR(36) NOT NULL PRIMARY KEY,
    biller_id CHAR(36) NOT NULL,
    biller_code VARCHAR(50) NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    file_hash CHAR(64) NOT NULL,
    settlement_date DATE NULL,
    raw_content LONGTEXT NOT NULL,
    total_records INT NOT NULL DEFAULT 0,
    valid_records INT NOT NULL DEFAULT 0,
    invalid_records INT NOT NULL DEFAULT 0,
    duplicate_records INT NOT NULL DEFAULT 0,
    status VARCHAR(30) NOT NULL,
    uploaded_by CHAR(36) NULL,
    uploaded_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_settlement_files_biller FOREIGN KEY (biller_id) REFERENCES billers (biller_id),
    CONSTRAINT uk_settlement_files_biller_hash UNIQUE (biller_code, file_hash)
);

CREATE INDEX idx_settlement_files_biller_date ON settlement_files (biller_code, uploaded_at);

CREATE TABLE settlement_records (
    record_id CHAR(36) NOT NULL PRIMARY KEY,
    file_id CHAR(36) NOT NULL,
    line_number INT NOT NULL,
    biller_transaction_ref VARCHAR(120) NULL,
    payment_reference VARCHAR(100) NULL,
    amount DECIMAL(19, 2) NULL,
    currency VARCHAR(10) NULL,
    settlement_status VARCHAR(30) NULL,
    transaction_date TIMESTAMP(6) NULL,
    raw_line VARCHAR(1000) NOT NULL,
    valid BOOLEAN NOT NULL,
    duplicate_record BOOLEAN NOT NULL DEFAULT FALSE,
    validation_error VARCHAR(500) NULL,
    CONSTRAINT fk_settlement_records_file FOREIGN KEY (file_id) REFERENCES settlement_files (file_id),
    CONSTRAINT uk_settlement_records_file_row UNIQUE (file_id, line_number)
);

CREATE INDEX idx_settlement_records_pay_ref ON settlement_records (payment_reference);

CREATE TABLE reconciliation_runs (
    reconciliation_id CHAR(36) NOT NULL PRIMARY KEY,
    file_id CHAR(36) NOT NULL,
    biller_id CHAR(36) NOT NULL,
    biller_code VARCHAR(50) NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    file_hash CHAR(64) NOT NULL,
    settlement_date DATE NULL,
    processed_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    triggered_by CHAR(36) NULL,
    total_settlement_records INT NOT NULL DEFAULT 0,
    matched_count INT NOT NULL DEFAULT 0,
    missing_paylink_count INT NOT NULL DEFAULT 0,
    missing_settlement_count INT NOT NULL DEFAULT 0,
    amount_mismatch_count INT NOT NULL DEFAULT 0,
    status_mismatch_count INT NOT NULL DEFAULT 0,
    duplicate_record_count INT NOT NULL DEFAULT 0,
    invalid_record_count INT NOT NULL DEFAULT 0,
    overall_status VARCHAR(30) NOT NULL,
    CONSTRAINT fk_reconciliation_file FOREIGN KEY (file_id) REFERENCES settlement_files (file_id),
    CONSTRAINT fk_reconciliation_biller FOREIGN KEY (biller_id) REFERENCES billers (biller_id),
    CONSTRAINT uk_reconciliation_file UNIQUE (file_id)
);

CREATE INDEX idx_reconciliation_runs_biller_date ON reconciliation_runs (biller_code, processed_at);

CREATE TABLE reconciliation_discrepancies (
    discrepancy_id CHAR(36) NOT NULL PRIMARY KEY,
    reconciliation_id CHAR(36) NOT NULL,
    discrepancy_type VARCHAR(40) NOT NULL,
    payment_id CHAR(36) NULL,
    payment_reference VARCHAR(100) NULL,
    biller_transaction_ref VARCHAR(120) NULL,
    expected_amount DECIMAL(19, 2) NULL,
    settled_amount DECIMAL(19, 2) NULL,
    expected_status VARCHAR(30) NULL,
    settled_status VARCHAR(30) NULL,
    currency VARCHAR(10) NULL,
    details VARCHAR(500) NOT NULL,
    resolution_status VARCHAR(30) NOT NULL DEFAULT 'OPEN',
    resolution_notes VARCHAR(500) NULL,
    resolved_by CHAR(36) NULL,
    resolved_at TIMESTAMP(6) NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_reconciliation_disc_run FOREIGN KEY (reconciliation_id) REFERENCES reconciliation_runs (reconciliation_id)
);

CREATE INDEX idx_reconciliation_disc_run ON reconciliation_discrepancies (reconciliation_id, discrepancy_type);
CREATE INDEX idx_reconciliation_disc_pay_ref ON reconciliation_discrepancies (payment_reference);
