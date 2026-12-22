#!/usr/bin/env bash
# Run only in a dedicated server directory (or an isolated CI copy).
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
if [[ -e .env || -e .secrets || -e data ]]; then
    echo "Expected a new installation without .env, .secrets or data" >&2
    exit 1
fi
postgres_password=$(openssl rand -hex 32)
database_password=$(openssl rand -hex 32)
jwt_secret=$(openssl rand -hex 48)
cat > .env <<EOF
SMARTMEAL_REGISTRY=ghcr.io/alekseevsergey93/smartmeal
POSTGRES_PASSWORD=$postgres_password
SMARTMEAL_DB_PASSWORD=$database_password
SMARTMEAL_JWT_SECRET=$jwt_secret
SMARTMEAL_ADMIN_EMAILS=
SMARTMEAL_DOMAIN=smartmeal.io
SMARTMEAL_WEB_PORT=8080
SMARTMEAL_GRAFANA_PORT=3000
SMARTMEAL_WOLT_SCHEDULING_ENABLED=false
SMARTMEAL_PRICING_CRON=-
SMARTMEAL_PRICING_CLEANUPCRON=-
FDC_API_KEY=DEMO_KEY
EOF
sh monitoring/init.sh
mkdir -p data/{images,reports,backups}
if [[ $EUID = 0 ]]; then
    chown 10001:10001 data/{images,reports}
fi
