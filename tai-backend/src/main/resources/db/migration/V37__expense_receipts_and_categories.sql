-- 1. Categories Mapleco uses day to day: transport and fuel apart, and loading/offloading.
--    Expenses already filed under 5330 stay there (their journal entries aren't rewritten).
UPDATE accounts SET name = 'Transport' WHERE code = '5330' AND name = 'Fuel and transport';
INSERT INTO accounts (code, name, account_type) VALUES
    ('5335', 'Fuel', 'EXPENSE'),
    ('5345', 'Loading and offloading', 'EXPENSE')
ON CONFLICT (code) DO NOTHING;
UPDATE accounts SET name = 'Office expenses and stationery' WHERE code = '5350' AND name = 'Office supplies and stationery';

-- 2. Receipts, invoices and other proof attached to an expense (photos or PDFs). The file
--    itself is kept on disk under app.upload.receipts-path; this row says what and who.
CREATE TABLE expense_attachments (
    id            BIGSERIAL PRIMARY KEY,
    expense_id    BIGINT       NOT NULL REFERENCES expenses (id) ON DELETE CASCADE,
    file_name     VARCHAR(255) NOT NULL,
    content_type  VARCHAR(100) NOT NULL,
    size_bytes    BIGINT       NOT NULL,
    storage_name  VARCHAR(100) NOT NULL UNIQUE,
    uploaded_by   BIGINT       REFERENCES users (id),
    uploaded_at   TIMESTAMP    NOT NULL DEFAULT now()
);
CREATE INDEX idx_expense_attachments_expense ON expense_attachments (expense_id);
