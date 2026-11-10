-- Stock requests: a storekeeper (or the reorder engine, source = AUTO) asks for stock for a
-- warehouse; an administrator approves or rejects it; an approved request becomes a draft PO.
-- PENDING -> APPROVED -> ORDERED, or PENDING -> REJECTED / CANCELLED.
CREATE TABLE stock_requests (
    id                 BIGSERIAL PRIMARY KEY,
    request_number     VARCHAR(30) NOT NULL UNIQUE,
    warehouse_id       BIGINT NOT NULL REFERENCES warehouses(id),
    status             VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    source             VARCHAR(10) NOT NULL DEFAULT 'MANUAL',
    notes              VARCHAR(1000),
    requested_by       BIGINT REFERENCES users(id),
    reviewed_by        BIGINT REFERENCES users(id),
    reviewed_at        TIMESTAMP,
    review_note        VARCHAR(500),
    purchase_order_id  BIGINT REFERENCES purchase_orders(id),
    created_at         TIMESTAMP NOT NULL DEFAULT now(),
    updated_at         TIMESTAMP NOT NULL DEFAULT now()
);

CREATE TABLE stock_request_lines (
    id                     BIGSERIAL PRIMARY KEY,
    stock_request_id       BIGINT NOT NULL REFERENCES stock_requests(id) ON DELETE CASCADE,
    product_id             BIGINT NOT NULL REFERENCES products(id),
    requested_quantity     NUMERIC(18,2) NOT NULL CHECK (requested_quantity > 0),
    -- Set on approval; the approver may lower (or zero, to drop) a line.
    approved_quantity      NUMERIC(18,2) CHECK (approved_quantity >= 0),
    reorder_suggestion_id  BIGINT REFERENCES reorder_suggestions(id),
    UNIQUE (stock_request_id, product_id)
);

CREATE INDEX idx_stock_requests_status ON stock_requests(status);
CREATE INDEX idx_stock_requests_warehouse ON stock_requests(warehouse_id);
CREATE INDEX idx_srql_request ON stock_request_lines(stock_request_id);
CREATE INDEX idx_srql_product ON stock_request_lines(product_id);
CREATE INDEX idx_srql_suggestion ON stock_request_lines(reorder_suggestion_id);

INSERT INTO document_sequences (name, next_value) VALUES ('STOCK_REQUEST', 1);
