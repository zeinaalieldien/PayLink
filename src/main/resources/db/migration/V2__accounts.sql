CREATE TABLE users (
    user_id CHAR(36) NOT NULL PRIMARY KEY,
    full_name VARCHAR(150) NOT NULL,
    phone_number VARCHAR(30) NOT NULL,
    email VARCHAR(150) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(30) NOT NULL,
    status VARCHAR(30) NOT NULL,
    verification_level VARCHAR(20) NOT NULL,
    daily_used_amount DECIMAL(19, 2) NOT NULL DEFAULT 0.00,
    limit_usage_date DATE NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_users_phone UNIQUE (phone_number),
    CONSTRAINT uk_users_email UNIQUE (email)
);

CREATE TABLE roles_permissions (
    role_permission_id CHAR(36) NOT NULL PRIMARY KEY,
    role_name VARCHAR(30) NOT NULL,
    permission_code VARCHAR(100) NOT NULL,
    CONSTRAINT uk_roles_permissions_pair UNIQUE (role_name, permission_code)
);

CREATE TABLE account_tier_limits (
    tier_level VARCHAR(20) NOT NULL PRIMARY KEY,
    daily_limit DECIMAL(19, 2) NOT NULL,
    min_transaction_amount DECIMAL(19, 2) NOT NULL,
    max_transaction_amount DECIMAL(19, 2) NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);

CREATE TABLE verification_requests (
    request_id CHAR(36) NOT NULL PRIMARY KEY,
    user_id CHAR(36) NOT NULL,
    status VARCHAR(20) NOT NULL,
    notes VARCHAR(500) NULL,
    reviewed_by CHAR(36) NULL,
    rejection_reason VARCHAR(500) NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reviewed_at TIMESTAMP NULL,
    CONSTRAINT fk_verification_requests_user FOREIGN KEY (user_id) REFERENCES users (user_id),
    CONSTRAINT fk_verification_requests_reviewer FOREIGN KEY (reviewed_by) REFERENCES users (user_id)
);

CREATE INDEX idx_verification_requests_status ON verification_requests (status, created_at);
CREATE INDEX idx_verification_requests_user ON verification_requests (user_id, status);

CREATE TABLE agent_profiles (
    agent_user_id CHAR(36) NOT NULL PRIMARY KEY,
    daily_limit DECIMAL(19, 2) NOT NULL,
    daily_used_amount DECIMAL(19, 2) NOT NULL DEFAULT 0.00,
    usage_date DATE NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT fk_agent_profiles_user FOREIGN KEY (agent_user_id) REFERENCES users (user_id)
);

CREATE TABLE agent_limit_breaches (
    breach_id CHAR(36) NOT NULL PRIMARY KEY,
    agent_user_id CHAR(36) NOT NULL,
    attempted_amount DECIMAL(19, 2) NOT NULL,
    daily_limit_at_time DECIMAL(19, 2) NOT NULL,
    used_amount_at_time DECIMAL(19, 2) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_agent_limit_breaches_agent FOREIGN KEY (agent_user_id) REFERENCES users (user_id)
);

CREATE INDEX idx_agent_limit_breaches_agent ON agent_limit_breaches (agent_user_id, created_at);

CREATE TABLE audit_logs (
    audit_id CHAR(36) NOT NULL PRIMARY KEY,
    actor_user_id CHAR(36) NULL,
    action VARCHAR(100) NOT NULL,
    entity_type VARCHAR(60) NOT NULL,
    entity_id VARCHAR(60) NOT NULL,
    correlation_id VARCHAR(64) NULL,
    details TEXT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_audit_logs_actor FOREIGN KEY (actor_user_id) REFERENCES users (user_id)
);

CREATE INDEX idx_audit_logs_entity ON audit_logs (entity_type, entity_id);
CREATE INDEX idx_audit_logs_created_at ON audit_logs (created_at);

-- Seed ERD reference rows for ROLES_PERMISSIONS
INSERT INTO roles_permissions (role_permission_id, role_name, permission_code) VALUES
    ('11111111-0000-0000-0000-000000000001', 'CUSTOMER', 'WALLET_ACCESS'),
    ('11111111-0000-0000-0000-000000000002', 'CUSTOMER', 'VERIFICATION_REQUEST'),
    ('11111111-0000-0000-0000-000000000003', 'AGENT', 'CASH_IN_OUT'),
    ('11111111-0000-0000-0000-000000000004', 'AGENT', 'ASSISTED_PAYMENT'),
    ('11111111-0000-0000-0000-000000000005', 'SUPPORT', 'ACCOUNT_BLOCK_UNBLOCK'),
    ('11111111-0000-0000-0000-000000000006', 'SUPPORT', 'REFUND_APPROVE'),
    ('11111111-0000-0000-0000-000000000007', 'ADMIN', 'LIMITS_AND_FEES_MANAGE'),
    ('11111111-0000-0000-0000-000000000008', 'ADMIN', 'VERIFICATION_DECIDE'),
    ('11111111-0000-0000-0000-000000000009', 'REGULATOR', 'AUDIT_EXPORT');

-- Seed Admin-configurable account tier limits (EGP)
INSERT INTO account_tier_limits (tier_level, daily_limit, min_transaction_amount, max_transaction_amount) VALUES
    ('BASIC', 5000.00, 5.00, 10000.00),
    ('VERIFIED', 30000.00, 5.00, 10000.00);
