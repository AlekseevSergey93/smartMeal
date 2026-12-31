#!/bin/sh
set -eu
# Wait for Flyway on both an empty volume and an existing database.
tries=0
until [ "$(psql -XAtc "SELECT to_regclass('monitoring.recipe_coverage') IS NOT NULL")" = t ]; do
    tries=$((tries+1))
    [ "$tries" -lt 90 ] || { echo "Missing monitoring schema after 180 seconds" >&2; exit 1; }
    sleep 2
done
MONITORING_PASSWORD=$(cat /run/secrets/monitoring_password)
test -n "$MONITORING_PASSWORD"
export MONITORING_PASSWORD
psql -X -v ON_ERROR_STOP=1 <<'SQL'
\getenv password MONITORING_PASSWORD
BEGIN;
SELECT 'CREATE ROLE smartmeal_grafana LOGIN' WHERE NOT EXISTS (
    SELECT FROM pg_roles WHERE rolname = 'smartmeal_grafana'
) \gexec
ALTER ROLE smartmeal_grafana LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION PASSWORD :'password';
ALTER ROLE smartmeal_grafana SET statement_timeout = '15s';
ALTER ROLE smartmeal_grafana SET default_transaction_read_only = on;
GRANT USAGE ON SCHEMA monitoring TO smartmeal_grafana;
GRANT SELECT ON monitoring.runs, monitoring.errors, monitoring.night_store,
    monitoring.nights, monitoring.alerts, monitoring.image_jobs, monitoring.image_progress,
    monitoring.cover_search, monitoring.cover_limits, monitoring.recipe_coverage TO smartmeal_grafana;
COMMIT;
SQL
