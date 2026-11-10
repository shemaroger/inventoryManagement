-- Authorization moves from role names to permissions: every endpoint now checks one capability
-- (hasAuthority('SALE_CREATE')), and a role is just the set of permissions granted to it here.
-- Admins can re-shape any role from the Roles & Permissions screen without a code change.
--
-- Roles follow the project scope: Administrator, Storekeeper, Salesperson, Accountant. MANAGER is
-- kept as an operations supervisor, and STAFF becomes view-only — it is what public
-- self-registration hands out, so it must not expose sales, customer or financial data.

INSERT INTO roles (name, description) VALUES
    ('STOREKEEPER', 'Manage stock, receive inventory, process returned stock, raise stock requests'),
    ('SALESPERSON', 'Record sales, issue invoices, manage customer balances, reverse incorrect sales'),
    ('ACCOUNTANT', 'Manage accounts and journal entries, cash and expenses, accounting reports');

UPDATE roles SET description = 'Full system access: users, permissions, settings, approvals, audit log' WHERE name = 'ADMIN';
UPDATE roles SET description = 'Operations supervisor: inventory, sales, purchasing and reports' WHERE name = 'MANAGER';
UPDATE roles SET description = 'View products and stock only — the role new self-registered accounts receive' WHERE name = 'STAFF';

-- PRODUCT_DELETE now means "deactivate a product" (products are never hard-deleted).
UPDATE permissions SET description = 'View products, stock, warehouses and forecasts' WHERE code = 'PRODUCT_VIEW';
UPDATE permissions SET description = 'Deactivate products' WHERE code = 'PRODUCT_DELETE';
UPDATE permissions SET description = 'View financial summaries on the dashboard, and analytics' WHERE code = 'REPORT_VIEW';

INSERT INTO permissions (code, description) VALUES
    ('SETTINGS_MANAGE', 'Edit company profile and system settings'),
    ('AUDIT_VIEW', 'View the audit log and review flagged activity'),
    ('CATALOG_MANAGE', 'Manage categories, brands, warehouses and branches'),
    ('STOCK_ADJUST', 'Adjust and transfer stock'),
    ('STOCK_RECEIVE', 'Receive goods against purchase orders'),
    ('STOCK_REQUEST_CREATE', 'Raise stock requests'),
    ('STOCK_REQUEST_APPROVE', 'Approve or reject stock requests'),
    ('RETURN_PROCESS', 'Record customer returns and returns to suppliers'),
    ('SALE_VIEW', 'View sales, invoices, customers and customer statements'),
    ('SALE_CREATE', 'Create, confirm, complete and cancel sales'),
    ('SALE_REVERSE', 'Reverse a completed sale'),
    ('SALE_CREDIT_OVERRIDE', 'Complete a credit sale beyond the customer''s credit limit'),
    ('CUSTOMER_MANAGE', 'Create, edit and deactivate customers'),
    ('PAYMENT_RECORD', 'Record customer payments'),
    ('PURCHASE_VIEW', 'View purchase orders, suppliers and supplier returns'),
    ('PURCHASE_MANAGE', 'Manage suppliers and purchase orders, act on reorder suggestions'),
    ('SUPPLIER_PAYMENT_RECORD', 'Record payments to suppliers'),
    ('ACCOUNTING_VIEW', 'View the chart of accounts, ledgers, journal entries and expenses'),
    ('ACCOUNT_MANAGE', 'Create, edit and deactivate accounts'),
    ('JOURNAL_POST', 'Post manual journal entries'),
    ('PERIOD_CLOSE', 'Close an accounting period'),
    ('CASH_MANAGE', 'Record expenses and reconcile bank lines'),
    ('FINANCIAL_REPORT_VIEW', 'View P&L, balance sheet, VAT, daily records and the business report');

-- Rebuild the built-in roles' permission sets from scratch (custom roles are left alone).
DELETE FROM role_permissions
WHERE role_id IN (SELECT id FROM roles WHERE name IN ('ADMIN', 'MANAGER', 'STAFF', 'STOREKEEPER', 'SALESPERSON', 'ACCOUNTANT'));

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p WHERE r.name = 'ADMIN';

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE r.name = 'MANAGER' AND p.code IN (
    'USER_VIEW', 'USER_INVITE', 'REPORT_VIEW', 'FINANCIAL_REPORT_VIEW',
    'PRODUCT_VIEW', 'PRODUCT_CREATE', 'PRODUCT_UPDATE', 'CATALOG_MANAGE',
    'STOCK_ADJUST', 'STOCK_RECEIVE', 'STOCK_REQUEST_CREATE', 'RETURN_PROCESS',
    'SALE_VIEW', 'SALE_CREATE', 'SALE_REVERSE', 'CUSTOMER_MANAGE', 'PAYMENT_RECORD',
    'PURCHASE_VIEW', 'PURCHASE_MANAGE', 'SUPPLIER_PAYMENT_RECORD',
    'ACCOUNTING_VIEW', 'JOURNAL_POST', 'CASH_MANAGE');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE r.name = 'STOREKEEPER' AND p.code IN (
    'PRODUCT_VIEW', 'STOCK_ADJUST', 'STOCK_RECEIVE', 'STOCK_REQUEST_CREATE', 'RETURN_PROCESS',
    'PURCHASE_VIEW', 'SALE_VIEW');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE r.name = 'SALESPERSON' AND p.code IN (
    'PRODUCT_VIEW', 'SALE_VIEW', 'SALE_CREATE', 'SALE_REVERSE', 'CUSTOMER_MANAGE', 'PAYMENT_RECORD', 'RETURN_PROCESS');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE r.name = 'ACCOUNTANT' AND p.code IN (
    'PRODUCT_VIEW', 'SALE_VIEW', 'PURCHASE_VIEW', 'PAYMENT_RECORD', 'SUPPLIER_PAYMENT_RECORD',
    'ACCOUNTING_VIEW', 'ACCOUNT_MANAGE', 'JOURNAL_POST', 'PERIOD_CLOSE', 'CASH_MANAGE',
    'FINANCIAL_REPORT_VIEW', 'REPORT_VIEW');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE r.name = 'STAFF' AND p.code IN ('PRODUCT_VIEW');
