-- Regular expenses: rent every month, casual wages every working day… Set up once; each time
-- one falls due it is listed to be recorded (amount adjustable) or skipped.
CREATE TABLE recurring_expenses (
    id                  BIGSERIAL PRIMARY KEY,
    name                VARCHAR(255)  NOT NULL,
    category_account_id BIGINT        NOT NULL REFERENCES accounts (id),
    payee               VARCHAR(150),
    -- The usual amount (VAT included). With variable_amount the last amount paid is suggested instead.
    amount              NUMERIC(18,2) NOT NULL CHECK (amount > 0),
    variable_amount     BOOLEAN       NOT NULL DEFAULT FALSE,
    has_vat             BOOLEAN       NOT NULL DEFAULT FALSE,
    frequency           VARCHAR(20)   NOT NULL CHECK (frequency IN ('DAILY', 'WEEKLY', 'MONTHLY', 'YEARLY')),
    -- DAILY: which weekdays (1 = Monday … 7 = Sunday), e.g. '1,2,3,4,5,6'.
    weekdays            VARCHAR(20),
    -- WEEKLY repeats on start_date's weekday, MONTHLY on its day of month, YEARLY on its date.
    start_date          DATE          NOT NULL,
    end_date            DATE,
    paid_method         VARCHAR(20)   NOT NULL,
    paid_account_id     BIGINT        REFERENCES payment_accounts (id),
    notes               VARCHAR(1000),
    active              BOOLEAN       NOT NULL DEFAULT TRUE,
    created_by          BIGINT        REFERENCES users (id),
    created_at          TIMESTAMP,
    updated_at          TIMESTAMP,
    CONSTRAINT chk_recurring_dates CHECK (end_date IS NULL OR end_date >= start_date)
);

-- Which occurrence an expense pays. A voided expense frees its occurrence to be recorded again.
ALTER TABLE expenses ADD COLUMN recurring_expense_id BIGINT REFERENCES recurring_expenses (id);
ALTER TABLE expenses ADD COLUMN due_date DATE;
CREATE UNIQUE INDEX uq_expenses_occurrence ON expenses (recurring_expense_id, due_date)
    WHERE recurring_expense_id IS NOT NULL AND status = 'RECORDED';

-- Occurrences deliberately not paid (e.g. no casual workers that day).
CREATE TABLE recurring_expense_skips (
    id                   BIGSERIAL PRIMARY KEY,
    recurring_expense_id BIGINT       NOT NULL REFERENCES recurring_expenses (id) ON DELETE CASCADE,
    due_date             DATE         NOT NULL,
    reason               VARCHAR(500),
    skipped_by           BIGINT       REFERENCES users (id),
    skipped_at           TIMESTAMP,
    CONSTRAINT uq_recurring_skip UNIQUE (recurring_expense_id, due_date)
);
