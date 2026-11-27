-- Fixed asset register: vehicles, computers, furniture, buildings… with monthly straight-line
-- depreciation and disposal (sale or write-off).

INSERT INTO accounts (code, name, account_type) VALUES
    ('1510', 'Accumulated Depreciation', 'ASSET'),
    ('4900', 'Gain on Disposal of Assets', 'REVENUE'),
    ('5500', 'Depreciation Expense', 'EXPENSE'),
    ('5510', 'Loss on Disposal of Assets', 'EXPENSE')
ON CONFLICT (code) DO NOTHING;

INSERT INTO permissions (code, description) VALUES
    ('ASSET_MANAGE', 'Register, depreciate and dispose of fixed assets')
ON CONFLICT (code) DO NOTHING;
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE p.code = 'ASSET_MANAGE' AND r.name IN ('ADMIN', 'MANAGER', 'ACCOUNTANT')
ON CONFLICT DO NOTHING;

CREATE TABLE fixed_assets (
    id                    BIGSERIAL PRIMARY KEY,
    asset_number          VARCHAR(30)   NOT NULL UNIQUE,
    name                  VARCHAR(255)  NOT NULL,
    category              VARCHAR(30)   NOT NULL,
    serial_number         VARCHAR(100),
    location              VARCHAR(150),
    assigned_to           VARCHAR(150),
    supplier              VARCHAR(150),
    invoice_reference     VARCHAR(100),
    acquisition_date      DATE          NOT NULL,
    -- What was paid, VAT included; vat_amount is reclaimed, so the asset's cost is the difference.
    amount_paid           NUMERIC(18,2) NOT NULL CHECK (amount_paid > 0),
    vat_amount            NUMERIC(18,2) NOT NULL DEFAULT 0 CHECK (vat_amount >= 0),
    -- NULL = not depreciated (land).
    useful_life_months    INTEGER       CHECK (useful_life_months IS NULL OR useful_life_months > 0),
    residual_value        NUMERIC(18,2) NOT NULL DEFAULT 0 CHECK (residual_value >= 0),
    -- PAID (cash, mobile money or bank) or EXISTING (owned before it was registered here).
    funding               VARCHAR(20)   NOT NULL,
    paid_method           VARCHAR(20),
    paid_account_id       BIGINT        REFERENCES payment_accounts (id),
    -- EXISTING assets: depreciation already taken before registration.
    opening_depreciation  NUMERIC(18,2) NOT NULL DEFAULT 0 CHECK (opening_depreciation >= 0),
    -- Depreciation runs for depreciation_months months from depreciation_start (first of a
    -- month): from the month after purchase, or for an EXISTING asset over its remaining life
    -- from the month after it was registered.
    depreciation_start    DATE          NOT NULL,
    depreciation_months   INTEGER,
    status                VARCHAR(20)   NOT NULL DEFAULT 'IN_USE',
    acquisition_entry_id  BIGINT        REFERENCES journal_entries (id),
    disposal_date         DATE,
    disposal_proceeds     NUMERIC(18,2),
    disposal_method       VARCHAR(20),
    disposal_account_id   BIGINT        REFERENCES payment_accounts (id),
    disposal_reason       VARCHAR(500),
    disposal_entry_id     BIGINT        REFERENCES journal_entries (id),
    void_reason           VARCHAR(500),
    notes                 VARCHAR(1000),
    created_by            BIGINT        REFERENCES users (id),
    created_at            TIMESTAMP,
    CONSTRAINT chk_fixed_assets_vat CHECK (vat_amount < amount_paid)
);
CREATE INDEX idx_fixed_assets_status ON fixed_assets (status);

-- Depreciation charged per asset per month.
CREATE TABLE fixed_asset_depreciation (
    id               BIGSERIAL PRIMARY KEY,
    asset_id         BIGINT        NOT NULL REFERENCES fixed_assets (id),
    period           DATE          NOT NULL,
    amount           NUMERIC(18,2) NOT NULL CHECK (amount > 0),
    journal_entry_id BIGINT        REFERENCES journal_entries (id),
    CONSTRAINT uq_asset_depreciation_period UNIQUE (asset_id, period)
);

INSERT INTO document_sequences (name, next_value) VALUES ('FIXED_ASSET', 1);
