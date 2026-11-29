-- Profit on every sale, and a minimum margin that can't be undercut without a manager's approval.

-- 1. The lowest margin a sale may make without approval: per product, else per category, else
--    company-wide. Margin = profit ÷ net selling price (after discount, before VAT).
ALTER TABLE company_settings ADD COLUMN min_margin_percent NUMERIC(5,2) NOT NULL DEFAULT 0
    CHECK (min_margin_percent >= 0 AND min_margin_percent < 100);
ALTER TABLE categories ADD COLUMN min_margin_percent NUMERIC(5,2)
    CHECK (min_margin_percent >= 0 AND min_margin_percent < 100);
ALTER TABLE products ADD COLUMN min_margin_percent NUMERIC(5,2)
    CHECK (min_margin_percent >= 0 AND min_margin_percent < 100);

-- 2. What each line cost: the estimate while it's a quotation, fixed at completion to the cost
--    that went to Cost of Goods Sold. Lines completed before this existed get today's cost price.
ALTER TABLE sale_lines ADD COLUMN unit_cost NUMERIC(18,4);
UPDATE sale_lines sl SET unit_cost = p.cost_price FROM products p WHERE p.id = sl.product_id;

-- 3. Who allowed a sale below the minimum margin, and why.
ALTER TABLE sales ADD COLUMN price_approved_by BIGINT REFERENCES users (id);
ALTER TABLE sales ADD COLUMN price_approved_at TIMESTAMP;
ALTER TABLE sales ADD COLUMN price_approval_note VARCHAR(500);

INSERT INTO permissions (code, description) VALUES
    ('SALE_PRICE_APPROVE', 'Approve sales priced below the minimum margin')
ON CONFLICT (code) DO NOTHING;
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE p.code = 'SALE_PRICE_APPROVE' AND r.name IN ('ADMIN', 'MANAGER')
ON CONFLICT DO NOTHING;
