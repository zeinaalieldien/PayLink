CREATE TABLE billers (
    biller_id CHAR(36) NOT NULL PRIMARY KEY,
    code VARCHAR(50) NOT NULL,
    name VARCHAR(150) NOT NULL,
    description VARCHAR(500) NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT uk_billers_code UNIQUE (code)
);

CREATE INDEX idx_billers_active ON billers (active, name);

CREATE TABLE biller_services (
    service_id CHAR(36) NOT NULL PRIMARY KEY,
    biller_id CHAR(36) NOT NULL,
    service_code VARCHAR(60) NOT NULL,
    name VARCHAR(150) NOT NULL,
    description VARCHAR(500) NULL,
    service_category VARCHAR(40) NOT NULL,
    min_amount DECIMAL(19, 2) NOT NULL,
    max_amount DECIMAL(19, 2) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    CONSTRAINT fk_biller_services_biller FOREIGN KEY (biller_id) REFERENCES billers (biller_id),
    CONSTRAINT uk_biller_services_biller_code UNIQUE (biller_id, service_code),
    CONSTRAINT chk_biller_services_amounts CHECK (min_amount > 0.00 AND max_amount >= min_amount)
);

CREATE INDEX idx_biller_services_biller_active ON biller_services (biller_id, active);

CREATE TABLE biller_service_fields (
    field_id CHAR(36) NOT NULL PRIMARY KEY,
    service_id CHAR(36) NOT NULL,
    field_key VARCHAR(60) NOT NULL,
    label VARCHAR(120) NOT NULL,
    field_type VARCHAR(30) NOT NULL DEFAULT 'TEXT',
    required BOOLEAN NOT NULL DEFAULT TRUE,
    validation_regex VARCHAR(255) NULL,
    display_order INT NOT NULL DEFAULT 0,
    CONSTRAINT fk_biller_service_fields_service FOREIGN KEY (service_id) REFERENCES biller_services (service_id),
    CONSTRAINT uk_biller_service_fields_key UNIQUE (service_id, field_key)
);

CREATE INDEX idx_biller_service_fields_order ON biller_service_fields (service_id, display_order);

-- Seed example billers: ElectroCo (Electricity), AquaCo (Water), TopUpNet (Mobile top-up)
INSERT INTO billers (biller_id, code, name, description, active) VALUES
    ('44444444-0000-0000-0000-000000000001', 'ELECTROCO', 'ElectroCo', 'Electricity utility bill payment provider', TRUE),
    ('44444444-0000-0000-0000-000000000002', 'AQUACO', 'AquaCo', 'Water utility bill payment provider', TRUE),
    ('44444444-0000-0000-0000-000000000003', 'TOPUPNET', 'TopUpNet', 'Mobile prepaid top-up and recharge provider', TRUE);

INSERT INTO biller_services (service_id, biller_id, service_code, name, description, service_category, min_amount, max_amount, active) VALUES
    ('55555555-0000-0000-0000-000000000001', '44444444-0000-0000-0000-000000000001', 'ELECTRICITY_BILL', 'Electricity Bill Payment', 'Pay residential or commercial electricity bills', 'ELECTRICITY', 10.00, 10000.00, TRUE),
    ('55555555-0000-0000-0000-000000000002', '44444444-0000-0000-0000-000000000002', 'WATER_BILL', 'Water Bill Payment', 'Pay monthly municipal water bills', 'WATER', 10.00, 5000.00, TRUE),
    ('55555555-0000-0000-0000-000000000003', '44444444-0000-0000-0000-000000000003', 'MOBILE_TOPUP', 'Mobile Top-Up', 'Instant prepaid mobile balance recharge', 'MOBILE', 5.00, 1000.00, TRUE);

INSERT INTO biller_service_fields (field_id, service_id, field_key, label, field_type, required, validation_regex, display_order) VALUES
    ('66666666-0000-0000-0000-000000000001', '55555555-0000-0000-0000-000000000001', 'meterNumber', 'Meter Number', 'TEXT', TRUE, '^[0-9]{8,14}$', 1),
    ('66666666-0000-0000-0000-000000000002', '55555555-0000-0000-0000-000000000001', 'governorateCode', 'Governorate Code', 'TEXT', FALSE, '^[A-Z0-9]{2,10}$', 2),
    ('66666666-0000-0000-0000-000000000003', '55555555-0000-0000-0000-000000000002', 'subscriberNumber', 'Subscriber Account Number', 'TEXT', TRUE, '^[0-9]{6,12}$', 1),
    ('66666666-0000-0000-0000-000000000004', '55555555-0000-0000-0000-000000000003', 'mobileNumber', 'Mobile Number', 'PHONE', TRUE, '^01[0125][0-9]{8}$', 1);
