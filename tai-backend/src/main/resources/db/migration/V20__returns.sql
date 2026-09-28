-- Contra-revenue account: customer returns are debited here rather than straight to Sales
-- Revenue (4000), so the P&L still shows gross sales and returns separately. It is a REVENUE
-- account, so ReportService's signed net-movement arithmetic automatically nets it off revenue.
INSERT INTO accounts (code, name, account_type) VALUES
('4100', 'Sales Returns & Allowances', 'REVENUE');

-- Credit notes (customer returns) and debit notes (returns to suppliers) are numbered from the
-- same gapless counter table as invoices — see V19__sale_invoices.sql.
INSERT INTO document_sequences (name, next_value) VALUES
('CREDIT_NOTE', 1),
('DEBIT_NOTE', 1);

CREATE TABLE sales_returns (
    id              BIGSERIAL PRIMARY KEY,
    return_number   VARCHAR(30) NOT NULL UNIQUE,
    sale_id         BIGINT NOT NULL REFERENCES sales(id),
    return_date     DATE NOT NULL,
    refund_method   VARCHAR(20) NOT NULL,
    reason          VARCHAR(500) NOT NULL,
    subtotal        NUMERIC(18,2) NOT NULL,
    vat_amount      NUMERIC(18,2) NOT NULL,
    total_amount    NUMERIC(18,2) NOT NULL,
    created_by      BIGINT REFERENCES users(id),
    created_at      TIMESTAMP NOT NULL DEFAULT now()
);

CREATE TABLE sales_return_lines (
    id                BIGSERIAL PRIMARY KEY,
    sales_return_id   BIGINT NOT NULL REFERENCES sales_returns(id) ON DELETE CASCADE,
    sale_line_id      BIGINT NOT NULL REFERENCES sale_lines(id),
    product_id        BIGINT NOT NULL REFERENCES products(id),
    quantity          NUMERIC(18,2) NOT NULL CHECK (quantity > 0),
    unit_price        NUMERIC(18,2) NOT NULL,
    discount_percent  NUMERIC(5,2) NOT NULL DEFAULT 0,
    line_total        NUMERIC(18,2) NOT NULL,
    item_condition    VARCHAR(20) NOT NULL
);

CREATE TABLE purchase_returns (
    id                 BIGSERIAL PRIMARY KEY,
    return_number      VARCHAR(30) NOT NULL UNIQUE,
    purchase_order_id  BIGINT NOT NULL REFERENCES purchase_orders(id),
    return_date        DATE NOT NULL,
    refund_method      VARCHAR(20) NOT NULL,
    reason             VARCHAR(500) NOT NULL,
    subtotal           NUMERIC(18,2) NOT NULL,
    vat_amount         NUMERIC(18,2) NOT NULL,
    total_amount       NUMERIC(18,2) NOT NULL,
    created_by         BIGINT REFERENCES users(id),
    created_at         TIMESTAMP NOT NULL DEFAULT now()
);

CREATE TABLE purchase_return_lines (
    id                      BIGSERIAL PRIMARY KEY,
    purchase_return_id      BIGINT NOT NULL REFERENCES purchase_returns(id) ON DELETE CASCADE,
    purchase_order_line_id  BIGINT NOT NULL REFERENCES purchase_order_lines(id),
    product_id              BIGINT NOT NULL REFERENCES products(id),
    quantity                NUMERIC(18,2) NOT NULL CHECK (quantity > 0),
    unit_cost               NUMERIC(18,2) NOT NULL,
    line_total              NUMERIC(18,2) NOT NULL
);

CREATE INDEX idx_sr_sale ON sales_returns(sale_id);
CREATE INDEX idx_srl_return ON sales_return_lines(sales_return_id);
CREATE INDEX idx_srl_sale_line ON sales_return_lines(sale_line_id);
CREATE INDEX idx_pr_po ON purchase_returns(purchase_order_id);
CREATE INDEX idx_prl_return ON purchase_return_lines(purchase_return_id);
CREATE INDEX idx_prl_po_line ON purchase_return_lines(purchase_order_line_id);
