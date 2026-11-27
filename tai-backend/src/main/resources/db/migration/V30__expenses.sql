-- Business expenses as records of their own (EXP-000001…), each posting one journal entry.
-- Categories are EXPENSE accounts in the chart, so the Profit & Loss shows each kind of cost.

INSERT INTO accounts (code, name, account_type) VALUES
    ('5300', 'Rent', 'EXPENSE'),
    ('5310', 'Salaries and wages', 'EXPENSE'),
    ('5320', 'Electricity and water', 'EXPENSE'),
    ('5330', 'Fuel and transport', 'EXPENSE'),
    ('5340', 'Vehicle repairs and maintenance', 'EXPENSE'),
    ('5350', 'Office supplies and stationery', 'EXPENSE'),
    ('5360', 'Phone and internet', 'EXPENSE'),
    ('5370', 'Bank and mobile money charges', 'EXPENSE'),
    ('5380', 'Taxes, licences and fees', 'EXPENSE'),
    ('5390', 'Marketing and advertising', 'EXPENSE'),
    ('5400', 'Professional services', 'EXPENSE'),
    ('5410', 'Security and cleaning', 'EXPENSE'),
    ('5420', 'Insurance', 'EXPENSE'),
    ('5430', 'Repairs and maintenance (premises)', 'EXPENSE'),
    ('5490', 'Other expenses', 'EXPENSE')
ON CONFLICT (code) DO NOTHING;

CREATE TABLE expenses (
    id                  BIGSERIAL PRIMARY KEY,
    expense_number      VARCHAR(30)   NOT NULL UNIQUE,
    expense_date        DATE          NOT NULL,
    category_account_id BIGINT        NOT NULL REFERENCES accounts (id),
    description         VARCHAR(255)  NOT NULL,
    payee               VARCHAR(150),
    reference           VARCHAR(100),
    -- What was paid, VAT included. vat_amount is the part reclaimed as input VAT (0 if none).
    amount              NUMERIC(18,2) NOT NULL CHECK (amount > 0),
    vat_amount          NUMERIC(18,2) NOT NULL DEFAULT 0 CHECK (vat_amount >= 0),
    paid_method         VARCHAR(20)   NOT NULL,
    paid_account_id     BIGINT        REFERENCES payment_accounts (id),
    notes               VARCHAR(1000),
    journal_entry_id    BIGINT        REFERENCES journal_entries (id),
    status              VARCHAR(20)   NOT NULL DEFAULT 'RECORDED',
    void_reason         VARCHAR(500),
    voided_at           TIMESTAMP,
    voided_by           BIGINT        REFERENCES users (id),
    created_by          BIGINT        REFERENCES users (id),
    created_at          TIMESTAMP,
    CONSTRAINT chk_expenses_vat CHECK (vat_amount < amount)
);
CREATE INDEX idx_expenses_date ON expenses (expense_date);
CREATE INDEX idx_expenses_category ON expenses (category_account_id);

-- Expenses recorded before this (journal entries only) become expense records.
INSERT INTO expenses (expense_number, expense_date, category_account_id, description, amount, paid_method,
                      journal_entry_id, status, void_reason, created_by, created_at)
SELECT 'EXP-' || LPAD(ROW_NUMBER() OVER (ORDER BY je.entry_date, je.id)::text, 6, '0'),
       je.entry_date,
       (SELECT l.account_id FROM journal_entry_lines l WHERE l.journal_entry_id = je.id AND l.debit_amount > 0
        ORDER BY l.debit_amount DESC LIMIT 1),
       LEFT(je.description, 255),
       (SELECT SUM(l.debit_amount) FROM journal_entry_lines l WHERE l.journal_entry_id = je.id),
       CASE WHEN EXISTS (SELECT 1 FROM journal_entry_lines l JOIN accounts a ON a.id = l.account_id
                         WHERE l.journal_entry_id = je.id AND l.credit_amount > 0 AND a.code = '1010')
            THEN 'BANK_TRANSFER' ELSE 'CASH' END,
       je.id,
       CASE WHEN EXISTS (SELECT 1 FROM journal_entries r WHERE r.reverses_entry_id = je.id) THEN 'VOIDED' ELSE 'RECORDED' END,
       (SELECT LEFT(r.description, 500) FROM journal_entries r WHERE r.reverses_entry_id = je.id),
       je.created_by,
       je.created_at
FROM journal_entries je
WHERE je.source_type = 'EXPENSE';

UPDATE journal_entries je SET source_id = e.id, reference = COALESCE(je.reference, e.expense_number)
FROM expenses e WHERE e.journal_entry_id = je.id;

INSERT INTO document_sequences (name, next_value) SELECT 'EXPENSE', COUNT(*) + 1 FROM expenses;
