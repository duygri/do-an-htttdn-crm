#!/usr/bin/env bash
set -euo pipefail
# Disposable containers only. Build exactly the Dockerfile used on Render.
name="crm-smoke-${GITHUB_RUN_ID:-$$}"
app="$name-app"; db="$name-db"
cleanup() {
  result=$?
  if [ "$result" -ne 0 ]; then docker logs "$app" 2>/dev/null || true; fi
  docker rm -f "$app" "$db" >/dev/null 2>&1 || true
  docker network rm "$name" >/dev/null 2>&1 || true
  exit "$result"
}
trap cleanup EXIT
docker build -t "$name" .
docker network create "$name" >/dev/null
docker run -d --name "$db" --network "$name" -e POSTGRES_DB=crm -e POSTGRES_PASSWORD=qa-only postgres:17 >/dev/null
for attempt in {1..30}; do docker exec "$db" pg_isready -U postgres >/dev/null 2>&1 && break; sleep 1; done
docker run -d --name "$app" --network "$name" -p 127.0.0.1::10000   -e PORT=10000 -e DB_URL="jdbc:postgresql://$db:5432/crm" -e DB_USERNAME=postgres -e DB_PASSWORD=qa-only   -e JWT_SECRET=ci-only-synthetic-signing-key-0123456789abcdef0123456789   -e PUBLIC_ORIGIN=https://example.test -e BREVO_ENABLED=false -e EMAIL_OUTBOX_WORKER_ENABLED=false   "$name" >/dev/null
ready() {
  # Docker may allocate a different ephemeral host port when restarting.
  port=$(docker port "$app" 10000/tcp | sed 's/.*://')
  origin="http://127.0.0.1:$port"
  for attempt in {1..60}; do curl -fsS "$origin/healthz" >/dev/null 2>&1 && return 0; sleep 2; done
  echo "Health check failed at $origin" >&2
  curl --max-time 5 -i "$origin/healthz" >&2 || true
  return 1
}
ready
for route in / /manager/login /admin/login /dat-hang; do page=$(curl -fsS "$origin$route"); grep -qi '<!doctype html' <<<"$page"; done
[ "$(curl -s -o /tmp/crm-api-error.json -w '%{http_code}' "$origin/api/not-found")" = 404 ]
grep -Eq '"code"[[:space:]]*:[[:space:]]*"NOT_FOUND"' /tmp/crm-api-error.json
[ "$(curl -s -o /dev/null -w '%{http_code}' "$origin/api/account/membership")" = 401 ]
[ "$(docker exec "$db" psql -U postgres -d crm -Atc 'select count(*) from customers')" = 0 ]
docker exec "$db" psql -U postgres -d crm -v ON_ERROR_STOP=1 -c "insert into app_settings(setting_key,setting_value) values('qa.persistence','kept')" >/dev/null
docker restart "$app" >/dev/null
ready
[ "$(docker exec "$db" psql -U postgres -d crm -Atc "select count(*) from app_settings where setting_key='qa.persistence' and setting_value='kept'")" = 1 ]
[ "$(docker exec "$db" psql -U postgres -d crm -Atc "select count(*) from flyway_schema_history where version='1' and success")" = 1 ]
echo 'Docker image, routes, authentication boundary and Flyway restart passed.'
