#!/bin/sh
set -eu
MONITORING_PASSWORD=$(cat /run/secrets/monitoring_password)
export MONITORING_PASSWORD
mkdir -p "$GF_PATHS_PROVISIONING/plugins"
cp -R /monitoring/provisioning/. "$GF_PATHS_PROVISIONING/"
routes="$GF_PATHS_PROVISIONING/alerting/routes.yml"
# The first matching route delivers only critical alerts, the fallback stays in Grafana.
if [ -n "${SMARTMEAL_TELEGRAM_CHAT_ID:-}" ]; then
    printf '%s' "$SMARTMEAL_TELEGRAM_CHAT_ID" | grep -Eq '^-?[0-9]+$' || {
        echo 'Invalid Telegram chat ID' >&2
        exit 1
    }
    TELEGRAM_TOKEN=$(cat /run/secrets/telegram_bot_token)
    [ -n "$TELEGRAM_TOKEN" ] || { echo 'Missing Telegram token' >&2; exit 1; }
    export TELEGRAM_TOKEN
    cp /monitoring/telegram.yml "$GF_PATHS_PROVISIONING/alerting/telegram.yml"
    sed -i '/# telegram-route/r /monitoring/telegram-route.yml' "$routes"
else
    echo 'Telegram disabled (no chat ID)'
fi
exec /run.sh
