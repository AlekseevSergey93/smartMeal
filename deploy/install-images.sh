#!/usr/bin/env bash
# Invoked by launch-images.sh. No credentials or filesystem access given to GitHub Actions.
set -euo pipefail
export PATH=/usr/sbin:/usr/bin:/sbin:/bin LC_ALL=C
umask 077
cd /opt/smartmeal
[[ $EUID = 0 && -s data/release && ! -e data/deploy.pending ]]
[[ $(printf '%s' "$2" | sha256sum | cut -d' ' -f1) = "$1" ]]
exec 9>data/operation.lock
flock -w 60 9 || { echo "Deployment or import in progress" >&2; exit 1; }
compose() { bash deploy/sm.sh compose "$@"; }
sql() { compose exec -T postgres psql -XqAt -v ON_ERROR_STOP=1 -U smart_meal -d smart_meal "$@"; }
app=$(compose ps -q application)
[[ $(docker inspect -f '{{index .Config.Labels "io.smartmeal.cover-queue"}}' "$app") = 1 &&
   $(docker inspect -f '{{index .Config.Labels "org.opencontainers.image.revision"}}' "$app") = "$(<data/release)" &&
   $(sql -c "SELECT to_regclass('monitoring.image_progress') IS NOT NULL") = t ]] ||
   { echo "Wait for the WebP release on the VDS, then run this command again." >&2; exit 1; }
bash deploy/check.sh 8080
sql -c "SELECT count(*) AS recipes, count(image_path) AS stored, count(source_image_url) AS linked
        FROM recipe WHERE source='EDA_RU'" -x
df -h data/images
bash deploy/sm.sh backup

work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
printf '%s' "$2" | base64 -d | tar --no-same-owner -xzf - -C "$work"
for file in deploy/images.sh deploy/smartmeal-images.{service,timer} monitoring/grant.sh \
    monitoring/grafana/dashboards/images.json monitoring/grafana/provisioning/alerting/images.yml \
    monitoring/grafana/telegram{,-route}.yml; do
    install -m 644 "$work/$file" "$file"
done
install -m 644 deploy/smartmeal-images.{service,timer} /etc/systemd/system/
systemctl daemon-reload
sql -c "GRANT SELECT ON monitoring.image_jobs, monitoring.image_progress TO smartmeal_grafana"
compose up -d --no-deps --force-recreate grafana
grafana="http://$(compose port grafana 3000)"
api() {
    printf 'user = "admin:%s"\n' "$(<.secrets/grafana_password)" |
        curl --config - --max-time 10 -fsS "$grafana/api/$1"
}
curl --retry 30 --retry-all-errors --retry-delay 2 --max-time 10 -fs "$grafana/api/health" |
    jq -e '.database == "ok"' >/dev/null
api dashboards/uid/sm-images | jq -e '.dashboard.uid == "sm-images"' >/dev/null
for attempt in {1..30}; do
    if api prometheus/grafana/api/v1/rules |
        jq -e '[.data.groups[] | select(.name == "Covers") | .rules[]] | length == 4 and all(.health == "ok")' >/dev/null; then
        break
    fi
    [[ $attempt -lt 30 ]] || { echo "Check the Covers alert group" >&2; exit 1; }
    sleep 4
done
if api v1/provisioning/policies | jq -e 'any(.routes[]; .receiver == "smartmeal-telegram")' >/dev/null; then
    echo "Telegram route enabled"
else
    echo "Telegram is disabled. Progress is available in Grafana."
fi
sql -c "INSERT INTO catalog_image_run(source) VALUES ('EDA_RU') ON CONFLICT DO NOTHING"
state=$(sql -c "SELECT state FROM catalog_image_run WHERE source='EDA_RU'")
case $state in
    RUNNING|WAITING) systemctl enable --now smartmeal-images.timer ;;
    *) echo "Existing state $state preserved. See sudo bash deploy/images.sh status"; exit ;;
esac
systemctl is-active smartmeal-images.timer
echo "Timer enabled. Follow with sudo journalctl -fu smartmeal-images.service"
