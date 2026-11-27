#!/usr/bin/env bash
# Rebuilds tai_demo_db from scratch: copies the setup (products, customers, suppliers,
# warehouses, accounts, settings) from tai_db — never its transactions — then simulates
# 12 months of business through the real API. Takes about a minute. tai_db is only read.
set -euo pipefail
cd "$(dirname "$0")/../.."
PSQL="${PSQL:-psql}"; PG_DUMP="${PG_DUMP:-pg_dump}"; DB_USER="${DB_USER:-tai_user}"
export PSQL

# Check before anything is deleted: the simulation needs port 8099 free.
if lsof -iTCP:8099 -sTCP:LISTEN -n -P >/dev/null 2>&1; then
  echo "Port 8099 is in use — stop what is running there first (lsof -iTCP:8099 -sTCP:LISTEN). Nothing was changed."
  exit 1
fi

echo "Copying setup from tai_db into tai_demo_db…"
{ echo "DROP SCHEMA public CASCADE; CREATE SCHEMA public;"
  "$PG_DUMP" -U "$DB_USER" -d tai_db --no-owner | sed '/^SET transaction_timeout/d'
} | "$PSQL" -q -U "$DB_USER" -d tai_demo_db -v ON_ERROR_STOP=1 >/dev/null
# Transactions in tai_db (if the business has started) must not end up in the demo.
"$PSQL" -q -U "$DB_USER" -d tai_demo_db -v ON_ERROR_STOP=1 -c "
  TRUNCATE accounting_alerts, accounting_check_runs, expenses, recurring_expense_skips, recurring_expenses, fixed_asset_depreciation,
    fixed_assets, opening_balance_lines, opening_balances, journal_entry_lines, journal_entries, sale_paid_with, sale_payments,
    sales_return_lines, sales_returns, sale_lines, sales, purchase_return_lines, purchase_returns, supplier_payments,
    purchase_order_lines, purchase_orders, stock_adjustments, stock_anomalies, stock_request_lines, stock_requests,
    reorder_suggestions, stock_items, notifications RESTART IDENTITY;
  UPDATE customers SET current_balance = 0; UPDATE document_sequences SET next_value = 1;"

echo "Starting a temporary backend on :8099 for the simulation…"
./mvnw -q compile
LOG=$(mktemp)
./mvnw -q spring-boot:run -Dspring-boot.run.arguments="--server.port=8099 \
--spring.datasource.url=jdbc:postgresql://localhost:5432/tai_demo_db --app.otp.debug-expose-code=true \
--app.auth.self-registration-enabled=true --app.mail.enabled=false --app.reorder.realtime-enabled=false" >"$LOG" 2>&1 &
BACKEND=$!
trap 'kill $BACKEND 2>/dev/null || true' EXIT
until grep -q "Started TaiApplication" "$LOG"; do
  if grep -q "APPLICATION FAILED" "$LOG"; then cat "$LOG"; exit 1; fi; sleep 1
done

python3 scripts/demo/seed_demo.py
echo "Done. Start it with scripts/demo/run-demo.sh"
