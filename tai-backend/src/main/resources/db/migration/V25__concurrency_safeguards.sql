-- Last line of defence behind StockService's insufficient-stock check: whatever happens in the
-- application, the database itself refuses negative stock.
ALTER TABLE stock_items ADD CONSTRAINT chk_stock_items_quantity_non_negative CHECK (quantity >= 0);

-- Optimistic-lock version for Customer.currentBalance, which sales, payments and returns all change.
ALTER TABLE customers ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
