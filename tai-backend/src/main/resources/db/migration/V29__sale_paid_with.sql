-- How the money paid at the time of sale was split: e.g. part cash, part mobile money. One row
-- per method/account. For a CASH sale the rows add up to the total; for a CREDIT sale with a
-- partial payment they add up to deposit_amount.
CREATE TABLE sale_paid_with (
    id         BIGSERIAL PRIMARY KEY,
    sale_id    BIGINT        NOT NULL REFERENCES sales (id) ON DELETE CASCADE,
    method     VARCHAR(20)   NOT NULL,
    account_id BIGINT        REFERENCES payment_accounts (id),
    amount     NUMERIC(18,2) NOT NULL CHECK (amount > 0)
);
CREATE INDEX idx_sale_paid_with_sale ON sale_paid_with (sale_id);

-- Existing partial payments become a single row each. Cash sales made before this keep using
-- sales.deposit_method.
INSERT INTO sale_paid_with (sale_id, method, account_id, amount)
SELECT id, COALESCE(deposit_method, 'CASH'), deposit_account_id, deposit_amount
FROM sales WHERE payment_type = 'CREDIT' AND deposit_amount > 0;
