-- Gapless per-document-type counters (INVOICE now; credit notes etc. later). A plain Postgres
-- SEQUENCE isn't used because nextval() is never rolled back — a sale completion that fails
-- after drawing a number (e.g. insufficient stock on a later line) would leave a hole in the
-- invoice series, which tax authorities treat as a missing invoice. A row locked FOR UPDATE
-- inside the completing transaction is rolled back along with it.
CREATE TABLE document_sequences (
    name        VARCHAR(50) PRIMARY KEY,
    next_value  BIGINT NOT NULL
);

ALTER TABLE sales ADD COLUMN invoice_number VARCHAR(30) UNIQUE;
ALTER TABLE sales ADD COLUMN invoice_date DATE;

-- Backfill sales completed before invoicing existed, in the order they were completed.
-- updated_at is the best available proxy for the completion time (nothing touches a sale row
-- after COMPLETED), falling back to sale_date.
WITH numbered AS (
    SELECT id,
           COALESCE(updated_at::date, sale_date) AS completed_on,
           ROW_NUMBER() OVER (ORDER BY COALESCE(updated_at, sale_date::timestamp), id) AS n
    FROM sales
    WHERE status = 'COMPLETED'
)
UPDATE sales s
SET invoice_number = 'INV-' || LPAD(numbered.n::text, 6, '0'),
    invoice_date   = numbered.completed_on
FROM numbered
WHERE s.id = numbered.id;

INSERT INTO document_sequences (name, next_value)
SELECT 'INVOICE', COUNT(*) + 1 FROM sales WHERE status = 'COMPLETED';
