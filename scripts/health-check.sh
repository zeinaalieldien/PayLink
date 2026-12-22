#!/usr/bin/env bash
set -euo pipefail

APP_PORT="${APP_PORT:-8080}"
TIMEOUT_SECONDS="${HEALTH_TIMEOUT_SECONDS:-120}"
HEALTH_URL="http://127.0.0.1:${APP_PORT}/actuator/health"

echo "Checking backing infrastructure container health (paylink-mysql, paylink-rabbitmq)..."
for container in paylink-mysql paylink-rabbitmq; do
  status="$(docker inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "$container" 2>/dev/null || echo "missing")"
  if [[ "$status" != "healthy" ]]; then
    echo "ERROR: Critical infrastructure container '$container' state is '$status'."
    exit 1
  fi
  echo "  - $container: $status"
done

echo "Waiting for PayLink Actuator health at ${HEALTH_URL} (timeout=${TIMEOUT_SECONDS}s)..."
deadline=$((SECONDS + TIMEOUT_SECONDS))
while (( SECONDS < deadline )); do
  app_status="$(docker inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' paylink-app 2>/dev/null || echo "missing")"
  if [[ "$app_status" == "unhealthy" || "$app_status" == "exited" || "$app_status" == "dead" || "$app_status" == "missing" ]]; then
    echo "ERROR: Container 'paylink-app' entered fatal state '$app_status'."
    exit 1
  fi

  if body="$(curl -fsS "$HEALTH_URL" 2>/dev/null)"; then
    if python3 -c '
import json, sys
data = json.loads(sys.argv[1])
overall = data.get("status")
comps = data.get("components", {})
db_status = comps.get("db", {}).get("status")
rabbit_status = comps.get("rabbit", {}).get("status")
if overall == "UP" and db_status == "UP" and rabbit_status == "UP":
    print(f"Actuator health verified: status={overall}, db={db_status}, rabbit={rabbit_status}")
    sys.exit(0)
sys.exit(1)
' "$body" 2>/dev/null; then
      echo "  - paylink-app container state: $app_status"
      exit 0
    fi
  fi
  sleep 3
done

echo "ERROR: Application or backing infrastructure health check failed at ${HEALTH_URL}"
exit 1
