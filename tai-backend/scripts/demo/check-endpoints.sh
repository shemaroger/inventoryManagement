#!/usr/bin/env bash
# Tests every API endpoint against a throwaway copy of the demo database (tai_demo_db is not changed):
#  1. every GET endpoint as an Admin, a Storekeeper and a Salesperson — each must answer, and each role
#     must get exactly what its permissions allow;
#  2. every write endpoint through real business flows (buy → sell → get paid → returns → expenses →
#     assets → accounting → admin), then the books must still balance.
# Takes about two minutes. Needs the demo database (scripts/demo/reset-demo.sh) and port 8098 free.
set -euo pipefail
cd "$(dirname "$0")/../.."
PSQL="${PSQL:-psql}"; DB_USER="${DB_USER:-tai_user}"; COPY=tai_check_db; PORT=8098
HERE=scripts/demo/endpoint-check
if lsof -iTCP:$PORT -sTCP:LISTEN -n -P >/dev/null 2>&1; then echo "Port $PORT is in use — stop what runs there first."; exit 1; fi

echo "Copying tai_demo_db to ${COPY}…"
dropdb --if-exists $COPY 2>/dev/null || true
createdb -O "$DB_USER" $COPY
pg_dump -U "$DB_USER" -d tai_demo_db --no-owner | sed '/^SET transaction_timeout/d' | "$PSQL" -q -U "$DB_USER" -d $COPY -v ON_ERROR_STOP=1 >/dev/null
# Check users with the demo password, one per role, so the demo staff's login limits aren't touched.
"$PSQL" -q -U "$DB_USER" -d $COPY -v ON_ERROR_STOP=1 -c "
  INSERT INTO users (full_name, email, password_hash, is_active, created_at, updated_at)
  SELECT v.name, v.email, u.password_hash, TRUE, now(), now()
  FROM (VALUES ('Check Admin', 'check-admin@tai.local'), ('Check Store', 'check-store@tai.local'), ('Check Sales', 'check-sales@tai.local')) v(name, email)
  CROSS JOIN (SELECT password_hash FROM users WHERE email = 'patrick.nshimiyimana@mapleco-demo.rw') u;
  INSERT INTO user_roles (user_id, role_id) SELECT u.id, r.id FROM users u JOIN roles r ON
    (u.email, r.name) IN (('check-admin@tai.local', 'ADMIN'), ('check-store@tai.local', 'STOREKEEPER'), ('check-sales@tai.local', 'SALESPERSON'));"

echo "Starting a backend on :${PORT} against the copy…"
./mvnw -q compile
UPLOADS=$(mktemp -d); LOG=$(mktemp)
./mvnw -q spring-boot:run -Dspring-boot.run.arguments="--server.port=$PORT --spring.datasource.url=jdbc:postgresql://localhost:5432/$COPY \
--app.otp.debug-expose-code=true --app.mail.enabled=false --app.reorder.realtime-enabled=false \
--app.upload.base-path=$UPLOADS/products --app.upload.receipts-path=$UPLOADS/receipts" >"$LOG" 2>&1 &
BACKEND=$!
cleanup() { kill $BACKEND 2>/dev/null || true; pkill -f "server.port=$PORT" 2>/dev/null || true; sleep 2; dropdb --if-exists $COPY 2>/dev/null || true; rm -rf "$UPLOADS"; }
trap cleanup EXIT
until grep -q "Started TaiApplication" "$LOG"; do
  if grep -q "APPLICATION FAILED" "$LOG"; then cat "$LOG"; exit 1; fi; sleep 1
done

python3 $HERE/list_endpoints.py src/main/java "$UPLOADS/endpoints.json"
echo; echo "== Read endpoints, as three roles"
set +e
PSQL="$PSQL" python3 $HERE/read_sweep.py "http://localhost:$PORT/api" $COPY "$UPLOADS/endpoints.json"; READS=$?
echo; echo "== Write endpoints, through business flows"
python3 $HERE/write_flows.py "http://localhost:$PORT/api" $COPY "$UPLOADS/endpoints.json" > "$UPLOADS/writes.log" 2>&1; WRITES=$?
grep -E '^  BAD' "$UPLOADS/writes.log" || true
sed -n '/— Checks afterwards/,$p' "$UPLOADS/writes.log"
grep -q '— Checks afterwards' "$UPLOADS/writes.log" || tail -15 "$UPLOADS/writes.log"
set -e
echo; [ $READS -eq 0 ] && [ $WRITES -eq 0 ] && echo "ALL ENDPOINTS PASSED" || { echo "SOME CHECKS FAILED (see above)"; exit 1; }
