#!/bin/sh
# Create local credentials once. The parent protects the files on the host. Compose mounts
# individual secrets read-only for containers using different numeric user IDs.
set -eu
cd "$(dirname "$0")/.."
umask 077
mkdir -p .secrets
chmod 700 .secrets
for name in grafana_password grafana_key monitoring_password; do
    if [ ! -s ".secrets/$name" ]; then
        openssl rand -hex 32 > ".secrets/$name"
        chmod 444 ".secrets/$name"
    fi
done
if [ ! -f .secrets/telegram_bot_token ]; then
    printf '' > .secrets/telegram_bot_token
fi
if ! grep -qs '^SMARTMEAL_TELEGRAM_CHAT_ID=' .env; then
    printf '\nSMARTMEAL_TELEGRAM_CHAT_ID=\n' >> .env
fi
