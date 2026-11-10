-- Partial payment: on a CREDIT sale, the part the customer pays straight away. It is recorded as
-- a payment when the sale is completed; the rest stays on the customer's account.
ALTER TABLE sales ADD COLUMN deposit_amount NUMERIC(18,2) NOT NULL DEFAULT 0 CHECK (deposit_amount >= 0);
ALTER TABLE sales ADD COLUMN deposit_method VARCHAR(20);
