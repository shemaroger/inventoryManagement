-- Expenses get their own permissions, so a shop manager or cashier can record what they spend
-- without being given access to the accounting pages. Whoever could use expenses before keeps it.
INSERT INTO permissions (code, description) VALUES
    ('EXPENSE_VIEW', 'See expenses, their receipts and the expense report'),
    ('EXPENSE_RECORD', 'Record and void expenses, attach receipts and manage regular expenses')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id)
SELECT DISTINCT rp.role_id, p.id
FROM role_permissions rp
JOIN permissions old ON old.id = rp.permission_id AND old.code IN ('ACCOUNTING_VIEW', 'CASH_MANAGE')
CROSS JOIN permissions p
WHERE p.code = 'EXPENSE_VIEW'
ON CONFLICT DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id)
SELECT DISTINCT rp.role_id, p.id
FROM role_permissions rp
JOIN permissions old ON old.id = rp.permission_id AND old.code = 'CASH_MANAGE'
CROSS JOIN permissions p
WHERE p.code = 'EXPENSE_RECORD'
ON CONFLICT DO NOTHING;

UPDATE permissions SET description = 'Reconcile Cash and Bank against statements' WHERE code = 'CASH_MANAGE';
