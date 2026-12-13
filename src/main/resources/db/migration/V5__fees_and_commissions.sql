CREATE TABLE fee_rules (
    rule_id CHAR(36) NOT NULL PRIMARY KEY,
    service_category VARCHAR(40) NOT NULL,
    strategy_type VARCHAR(30) NOT NULL,
    flat_amount DECIMAL(19, 2) NULL,
    rate_percent DECIMAL(7, 4) NULL,
    min_fee DECIMAL(19, 2) NULL,
    threshold_amount DECIMAL(19, 2) NULL,
    above_threshold_fee DECIMAL(19, 2) NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT uk_fee_rules_category UNIQUE (service_category)
);

CREATE TABLE promotions (
    promotion_id CHAR(36) NOT NULL PRIMARY KEY,
    code VARCHAR(50) NOT NULL,
    service_category VARCHAR(40) NULL,
    waive_fee BOOLEAN NOT NULL DEFAULT TRUE,
    auto_apply BOOLEAN NOT NULL DEFAULT FALSE,
    valid_from TIMESTAMP NOT NULL,
    valid_to TIMESTAMP NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT uk_promotions_code UNIQUE (code)
);

CREATE INDEX idx_promotions_active_window ON promotions (active, auto_apply, valid_from, valid_to);

CREATE TABLE commission_rules (
    rule_id CHAR(36) NOT NULL PRIMARY KEY,
    rule_code VARCHAR(50) NOT NULL,
    commission_percent DECIMAL(5, 2) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT uk_commission_rules_code UNIQUE (rule_code)
);

CREATE TABLE agent_commissions (
    commission_id CHAR(36) NOT NULL PRIMARY KEY,
    agent_user_id CHAR(36) NOT NULL,
    reference_id VARCHAR(100) NOT NULL,
    service_category VARCHAR(40) NOT NULL,
    collected_fee DECIMAL(19, 2) NOT NULL,
    commission_percent DECIMAL(5, 2) NOT NULL,
    commission_amount DECIMAL(19, 2) NOT NULL,
    status VARCHAR(20) NOT NULL,
    wallet_transaction_id CHAR(36) NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_agent_commissions_ref UNIQUE (reference_id),
    CONSTRAINT fk_agent_commissions_agent FOREIGN KEY (agent_user_id) REFERENCES users (user_id),
    CONSTRAINT fk_agent_commissions_tx FOREIGN KEY (wallet_transaction_id) REFERENCES wallet_transactions (tx_id)
);

CREATE INDEX idx_agent_commissions_agent ON agent_commissions (agent_user_id, created_at);

-- Seed agreed fee rules (Admin-configurable without redeployment)
INSERT INTO fee_rules (rule_id, service_category, strategy_type, flat_amount, rate_percent, min_fee, threshold_amount, above_threshold_fee, active) VALUES
    ('22222222-0000-0000-0000-000000000001', 'ELECTRICITY', 'FIXED', 2.50, NULL, NULL, NULL, NULL, TRUE),
    ('22222222-0000-0000-0000-000000000002', 'WATER', 'FIXED', 2.50, NULL, NULL, NULL, NULL, TRUE),
    ('22222222-0000-0000-0000-000000000003', 'MOBILE', 'PERCENTAGE_MIN', NULL, 1.5000, 1.00, NULL, NULL, TRUE),
    ('22222222-0000-0000-0000-000000000004', 'INTERNET', 'TIERED_THRESHOLD', 2.00, NULL, NULL, 200.00, 4.00, TRUE),
    ('22222222-0000-0000-0000-000000000005', 'P2P_TRANSFER', 'ZERO', 0.00, NULL, NULL, NULL, NULL, TRUE),
    ('22222222-0000-0000-0000-000000000006', 'TOP_UP', 'ZERO', 0.00, NULL, NULL, NULL, NULL, TRUE),
    ('22222222-0000-0000-0000-000000000007', 'CASH_IN', 'ZERO', 0.00, NULL, NULL, NULL, NULL, TRUE),
    ('22222222-0000-0000-0000-000000000008', 'CASH_OUT', 'ZERO', 0.00, NULL, NULL, NULL, NULL, TRUE);

-- Seed default 40% agent commission rule
INSERT INTO commission_rules (rule_id, rule_code, commission_percent, active) VALUES
    ('33333333-0000-0000-0000-000000000001', 'DEFAULT_AGENT_COMMISSION', 40.00, TRUE);
