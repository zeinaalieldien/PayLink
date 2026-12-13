CREATE TABLE ledger_entries (
    entry_id CHAR(36) NOT NULL PRIMARY KEY,
    journal_id CHAR(36) NOT NULL,
    wallet_id CHAR(36) NOT NULL,
    wallet_transaction_id CHAR(36) NULL,
    reference_id VARCHAR(100) NULL,
    direction VARCHAR(10) NOT NULL,
    entry_type VARCHAR(40) NOT NULL,
    amount DECIMAL(19, 2) NOT NULL,
    available_after DECIMAL(19, 2) NOT NULL,
    held_after DECIMAL(19, 2) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_ledger_wallet FOREIGN KEY (wallet_id) REFERENCES wallets (wallet_id),
    CONSTRAINT fk_ledger_wallet_tx FOREIGN KEY (wallet_transaction_id) REFERENCES wallet_transactions (tx_id),
    CONSTRAINT chk_ledger_amount_positive CHECK (amount > 0.00)
);

CREATE INDEX idx_ledger_wallet_created ON ledger_entries (wallet_id, created_at);
CREATE INDEX idx_ledger_journal ON ledger_entries (journal_id);
CREATE INDEX idx_ledger_reference ON ledger_entries (reference_id);
