-- Monthly sales targets: for the whole business (user_id NULL) or for one salesperson.
CREATE TABLE sales_targets (
    id          BIGSERIAL PRIMARY KEY,
    month       DATE          NOT NULL CHECK (EXTRACT(DAY FROM month) = 1),
    user_id     BIGINT        REFERENCES users (id),
    amount      NUMERIC(18,2) NOT NULL CHECK (amount > 0),
    updated_by  BIGINT        REFERENCES users (id),
    updated_at  TIMESTAMP     NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_sales_targets_month_user ON sales_targets (month, COALESCE(user_id, 0));

INSERT INTO permissions (code, description) VALUES
    ('TARGET_MANAGE', 'Set monthly sales targets for the business and each salesperson')
ON CONFLICT (code) DO NOTHING;
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r CROSS JOIN permissions p
WHERE p.code = 'TARGET_MANAGE' AND r.name IN ('ADMIN', 'MANAGER')
ON CONFLICT DO NOTHING;
