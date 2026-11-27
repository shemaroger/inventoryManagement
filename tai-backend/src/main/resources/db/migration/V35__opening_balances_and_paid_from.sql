-- 1. Cash purchase orders and supplier payments say where the money came from (Cash, or Bank
--    for mobile money and transfers) — before, both always came out of Cash.
ALTER TABLE purchase_orders ADD COLUMN paid_method VARCHAR(20);
ALTER TABLE purchase_orders ADD COLUMN paid_account_id BIGINT REFERENCES payment_accounts (id);
ALTER TABLE supplier_payments ADD COLUMN payment_method VARCHAR(20);
ALTER TABLE supplier_payments ADD COLUMN account_id BIGINT REFERENCES payment_accounts (id);

-- 2. When a product's cost price changes while it's in stock, the stock is revalued here so the
--    Inventory account keeps matching stock × cost price.
INSERT INTO accounts (code, name, account_type) VALUES ('5210', 'Inventory Revaluation', 'EXPENSE')
ON CONFLICT (code) DO NOTHING;

-- 3. Opening balances: what the business had on the day it started using TAI.
CREATE TABLE opening_balances (
    id               BIGSERIAL PRIMARY KEY,
    as_of_date       DATE          NOT NULL,
    cash             NUMERIC(18,2) NOT NULL DEFAULT 0 CHECK (cash >= 0),
    bank_total       NUMERIC(18,2) NOT NULL DEFAULT 0 CHECK (bank_total >= 0),
    stock_total      NUMERIC(18,2) NOT NULL DEFAULT 0 CHECK (stock_total >= 0),
    capital          NUMERIC(18,2) NOT NULL,
    journal_entry_id BIGINT        REFERENCES journal_entries (id),
    notes            VARCHAR(1000),
    -- POSTED, or UNDONE (reversed so it can be entered again).
    status           VARCHAR(20)   NOT NULL DEFAULT 'POSTED',
    created_by       BIGINT        REFERENCES users (id),
    created_at       TIMESTAMP     NOT NULL DEFAULT now()
);
CREATE TABLE opening_balance_lines (
    id                 BIGSERIAL PRIMARY KEY,
    opening_balance_id BIGINT        NOT NULL REFERENCES opening_balances (id) ON DELETE CASCADE,
    -- BANK (one company mobile money number or bank account) or STOCK (one product in one warehouse).
    kind               VARCHAR(10)   NOT NULL,
    payment_account_id BIGINT        REFERENCES payment_accounts (id),
    product_id         BIGINT        REFERENCES products (id),
    warehouse_id       BIGINT        REFERENCES warehouses (id),
    quantity           NUMERIC(18,2),
    unit_cost          NUMERIC(18,2),
    amount             NUMERIC(18,2) NOT NULL CHECK (amount >= 0)
);
