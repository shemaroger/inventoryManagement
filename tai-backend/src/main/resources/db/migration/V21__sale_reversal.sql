-- A sale reversal is a credit note that cancels everything still outstanding on a COMPLETED sale.
-- Unlike an ordinary return it may have to settle two ways at once — the unpaid part of a CREDIT
-- sale is credited to the customer's account, the part they already paid is refunded — so each
-- credit note now records how much of its total went each way instead of relying on
-- refund_method alone.
ALTER TABLE sales_returns ADD COLUMN credited_amount NUMERIC(18,2) NOT NULL DEFAULT 0;
ALTER TABLE sales_returns ADD COLUMN refunded_amount NUMERIC(18,2) NOT NULL DEFAULT 0;
ALTER TABLE sales_returns ADD COLUMN is_reversal BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE sales_returns
SET credited_amount = CASE WHEN refund_method = 'ACCOUNT_CREDIT' THEN total_amount ELSE 0 END,
    refunded_amount = CASE WHEN refund_method = 'ACCOUNT_CREDIT' THEN 0 ELSE total_amount END;

ALTER TABLE sales_returns ADD CONSTRAINT chk_sales_return_settlement
    CHECK (credited_amount >= 0 AND refunded_amount >= 0 AND credited_amount + refunded_amount = total_amount);
