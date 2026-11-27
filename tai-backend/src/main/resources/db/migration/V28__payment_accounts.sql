-- The company's own receiving accounts: mobile money numbers and bank accounts that customers pay
-- into. A sale's money paid now, and each later payment, can say which one received it.
CREATE TABLE payment_accounts (
    id             BIGSERIAL PRIMARY KEY,
    method         VARCHAR(20)  NOT NULL CHECK (method IN ('MOBILE_MONEY', 'BANK_TRANSFER')),
    provider       VARCHAR(100) NOT NULL,
    account_number VARCHAR(50)  NOT NULL,
    account_name   VARCHAR(150),
    active         BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMP,
    updated_at     TIMESTAMP,
    CONSTRAINT uq_payment_accounts_method_number UNIQUE (method, account_number)
);

ALTER TABLE sales ADD COLUMN deposit_account_id BIGINT REFERENCES payment_accounts (id);
ALTER TABLE sale_payments ADD COLUMN account_id BIGINT REFERENCES payment_accounts (id);
