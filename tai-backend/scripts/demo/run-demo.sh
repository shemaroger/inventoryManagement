#!/usr/bin/env bash
# Runs TAI on the demo database (tai_demo_db): 12 months of realistic Mapleco activity.
# Stop your normal backend first if it uses the same port. Sign in as any demo user (below);
# the login screen shows the one-time code, because demo emails can't receive mail.
#
#   Admin       patrick.nshimiyimana@mapleco-demo.rw
#   Manager     claudine.mukamana@mapleco-demo.rw
#   Sales       aline.uwase@mapleco-demo.rw, eric.habimana@mapleco-demo.rw
#   Storekeeper jean.niyonzima@mapleco-demo.rw
#   Accountant  grace.ingabire@mapleco-demo.rw
#   Password    Mapleco#2026
set -euo pipefail
cd "$(dirname "$0")/../.."
PORT="${PORT:-8080}"
exec ./mvnw -q spring-boot:run -Dspring-boot.run.arguments="--server.port=${PORT} \
--spring.datasource.url=jdbc:postgresql://localhost:5432/tai_demo_db \
--app.otp.debug-expose-code=true --app.mail.enabled=false --app.reorder.realtime-enabled=false"
