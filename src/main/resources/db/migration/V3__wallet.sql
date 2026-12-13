CREATE TABLE wallets (
    wallet_id CHAR(36) NOT NULL PRIMARY KEY,
    user_id CHAR(36) NULL,
    wallet_type VARCHAR(30) NOT NULL,
    owner_key VARCHAR(64) NOT NULL,
    available_balance DECIMAL(19, 2) NOT NULL DEFAULT 0.00,
    held_balance DECIMAL(19, 2) NOT NULL DEFAULT 0.00,
    currency VARCHAR(10) NOT NULL DEFAULT 'EGP',
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT uk_wallets_owner_key UNIQUE (owner_key),
    CONSTRAINT fk_wallets_user FOREIGN KEY (user_id) REFERENCES users (user_id),
    CONSTRAINT chk_wallets_balances_non_negative CHECK (
        wallet_type LIKE 'SYS_%' OR (available_balance >= 0.00 AND held_balance >= 0.00)
    )
);

CREATE INDEX idx_wallets_user_type ON wallets (user_id, wallet_type);

CREATE TABLE wallet_transactions (
    tx_id CHAR(36) NOT NULL PRIMARY KEY,
    tx_type VARCHAR(30) NOT NULL,
    source_wallet_id CHAR(36) NOT NULL,
    target_wallet_id CHAR(36) NOT NULL,
    amount DECIMAL(19, 2) NOT NULL,
    reference_id VARCHAR(100) NULL,
    status VARCHAR(20) NOT NULL,
    idempotency_key VARCHAR(120) NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_wallet_tx_source FOREIGN KEY (source_wallet_id) REFERENCES wallets (wallet_id),
    CONSTRAINT fk_wallet_tx_target FOREIGN KEY (target_wallet_id) REFERENCES wallets (wallet_id),
    CONSTRAINT chk_wallet_tx_amount_positive CHECK (amount > 0.00)
);

CREATE INDEX idx_wallet_tx_source ON wallet_transactions (source_wallet_id, created_at);
CREATE INDEX idx_wallet_tx_target ON wallet_transactions (target_wallet_id, created_at);
CREATE INDEX idx_wallet_tx_ref ON wallet_transactions (reference_id);

CREATE TABLE idempotency_records (
    idempotency_key VARCHAR(120) NOT NULL PRIMARY KEY,
    actor_user_id CHAR(36) NOT NULL,
    operation VARCHAR(60) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    http_status INT NOT NULL,
    response_body TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Seed internal system clearing wallets with deterministic owner_key uniqueness
INSERT INTO wallets (wallet_id, user_id, wallet_type, owner_key, available_balance, held_balance, currency, status) VALUES
    ('00000000-0000-0000-0000-000000000001', NULL, 'SYS_TOPUP_CLEARING', 'SYSTEM:SYS_TOPUP_CLEARING', 0.00, 0.00, 'EGP', 'ACTIVE'),
    ('00000000-0000-0000-0000-000000000002', NULL, 'SYS_BILLER_SETTLEMENT', 'SYSTEM:SYS_BILLER_SETTLEMENT', 0.00, 0.00, 'EGP', 'ACTIVE'),
    ('00000000-0000-0000-0000-000000000003', NULL, 'SYS_FEE_REVENUE', 'SYSTEM:SYS_FEE_REVENUE', 0.00, 0.00, 'EGP', 'ACTIVE'),
    ('00000000-0000-0000-0000-000000000004', NULL, 'SYS_COMMISSION_EXPENSE', 'SYSTEM:SYS_COMMISSION_EXPENSE', 0.00, 0.00, 'EGP', 'ACTIVE');
