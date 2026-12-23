#!/usr/bin/env bash
# Invoked by launch-vps.sh on an initialized server, with the catalog archive on stdin.
set -Eeuo pipefail
export PATH=/usr/sbin:/usr/bin:/sbin:/bin LC_ALL=C
umask 077
revision=${1:?Expected release commit}
digest=${2:?Expected catalog digest}
[[ $EUID = 0 && $revision =~ ^[0-9a-f]{40}$ && $digest =~ ^[0-9a-f]{64}$ ]]
cd /opt/smartmeal
exec 9>/run/smartmeal-first-start.lock
flock -n 9 || { echo "First start already running" >&2; exit 1; }
stage=preflight
trap 'echo "Failed at $stage (line $LINENO). Check the existing installation before retrying." >&2' ERR
[[ $(stat -c '%u:%a' .env data .secrets) = $'0:600\n0:700\n0:700' ]]
[[ ! -e data/first-start.complete && ! -e data/deploy.pending ]]
if [[ -e data/release ]]; then [[ $(<data/release) = "$revision" ]]; fi
compose() { bash deploy/sm.sh compose "$@"; }
sql() { compose exec -T postgres psql -XqAt -v ON_ERROR_STOP=1 -U smart_meal -d smart_meal "$@"; }
status() { curl --max-time 15 -sS -o /dev/null -w '%{http_code}' "$@"; }
compose --profile public config --format json </dev/null | jq -e '
    .services as $s |
    $s.caddy.environment.SMARTMEAL_DOMAIN == "smartmeal.io" and
    $s.application.environment.SMARTMEAL_ADMIN_EMAILS == "" and
    $s.grafana.environment.GF_AUTH_ANONYMOUS_ENABLED == "false" and
    $s.grafana.environment.GF_USERS_ALLOW_SIGN_UP == "false" and
    ([$s | del(.caddy) | to_entries[] | .key as $name | .value.ports[]? |
      [$name, .host_ip, .published]] | sort) ==
        [["grafana","127.0.0.1","3000"],["web","127.0.0.1","8080"]]
' >/dev/null
public_container=$(compose --profile public ps -q caddy </dev/null)
[[ -z $public_container ]]

stage=archive
work=$(mktemp -d "$PWD/data/first-start.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
cat > "$work/release.tar"
exec </dev/null
echo "$digest  $work/release.tar" | sha256sum -c -
(
    cd "$work"
    tar --warning=no-unknown-keyword --no-same-owner -xf release.tar
    sha256sum -c SHA256SUMS
)
IFS='|' read -r recipes covers ingredients steps < "$work/counts"
[[ $recipes =~ ^[1-9][0-9]*$ && $covers =~ ^[1-9][0-9]*$ ]]

stage=images
compose up -d --wait --wait-timeout 120 postgres redis
compose --profile public pull --policy missing node-exporter prometheus grafana caddy
registry=ghcr.io/alekseevsergey93/smartmeal
docker pull --quiet "$registry-app:main"
[[ $(docker image inspect --format '{{index .Config.Labels "org.opencontainers.image.revision"}}' \
    "$registry-app:main") = "$revision" ]]

stage=restore
if [[ ! -e data/initial-catalog ]]; then
    [[ ! -e data/release && -z $(find data/images -mindepth 1 -print -quit) ]]
    [[ $(sql -c "SELECT count(*) FROM pg_tables WHERE schemaname NOT IN ('pg_catalog','information_schema')") = 0 ]]
    mkdir "$work/images"
    tar --no-same-owner -xf "$work/images.tar" -C "$work/images"
    (cd "$work/images" && sha256sum --quiet -c ../images.sha256)
    chown -R 10001:10001 "$work/images"
    compose exec -T postgres pg_restore --exit-on-error --single-transaction --no-owner --no-acl \
        -U smart_meal -d smart_meal < "$work/db.dump"
    mv -T "$work/images" data/images
    echo "$digest" > data/initial-catalog
fi
[[ $(<data/initial-catalog) = "$digest" ]]
stage=verification
sql > "$work/restored" <<'SQL'
SELECT format('SELECT %L, count(*) FROM %I.%I', schemaname||'.'||tablename,schemaname,tablename)
FROM pg_tables WHERE schemaname NOT IN ('pg_catalog','information_schema')
\gexec
SQL
sort "$work/tables.txt" > "$work/expected"
sort "$work/restored" | diff -u "$work/expected" -
[[ $(sql -c 'SELECT (SELECT count(*) FROM users), (SELECT count(*) FROM refresh_token),
    (SELECT count(*) FROM user_profile), (SELECT count(*) FROM weight_history)') = '0|0|0|0' ]]
[[ $(sql -c 'SELECT count(*) FILTER(WHERE wolt_slug IS NOT NULL),
    count(*) FILTER(WHERE wolt_slug IS NULL) FROM store WHERE enabled') = '12|1' ]]
sql -c 'SELECT image_path FROM recipe WHERE image_path IS NOT NULL' > "$work/paths"
[[ $(wc -l < "$work/paths") = "$covers" ]]
while IFS= read -r file; do [[ -s data/images/$file ]]; done < "$work/paths"
(cd data/images && sha256sum --quiet -c "$work/images.sha256")
echo "Catalog verified: $recipes recipes, $covers covers, $ingredients ingredients, $steps steps, no accounts."

stage=deployment
if [[ ! -e data/release ]]; then
    bash deploy/sm.sh deploy "$revision"
fi
compose up -d node-exporter grafana
[[ $(compose port grafana 3000) = 127.0.0.1:3000 && $(compose port web 8080) = 127.0.0.1:8080 ]]
web=http://127.0.0.1:8080
curl -fsS "$web/api/v1/recipes?size=1&includeDuplicates=true" | jq -e --argjson n "$recipes" '.totalElements == $n' >/dev/null
read -r photo first < "$work/images.sha256"
[[ $(curl -fsS "$web/media/$first" | sha256sum | cut -d' ' -f1) = "$photo" ]]

stage=grafana
grafana=http://127.0.0.1:3000
grafana_api() {
    printf 'user = "admin:%s"\n' "$(<.secrets/grafana_password)" |
        curl --config - --max-time 15 -fsS "$grafana/api/$1"
}
echo "Waiting for Grafana..."
curl --retry 40 --retry-all-errors --retry-delay 3 --max-time 10 -fs "$grafana/api/health" |
    jq -e '.database == "ok"' >/dev/null
[[ $(status "$grafana/api/search") = 401 ]]
grafana_api org/users | jq -e 'length == 1 and .[0].login == "admin" and .[0].role == "Admin"' >/dev/null
grafana_api 'search?type=dash-db' | jq -e 'length == 5' >/dev/null
for uid in smartmeal-db smartmeal-prom; do
    grafana_api "datasources/uid/$uid/health" | jq -e '.status == "OK"' >/dev/null
done
echo "Grafana verified: private, one admin, five dashboards, both data sources OK."

stage=schedules
sed -i -e 's/^SMARTMEAL_WOLT_SCHEDULING_ENABLED=.*/SMARTMEAL_WOLT_SCHEDULING_ENABLED=true/' \
    -e 's/^SMARTMEAL_PRICING_CRON=.*/SMARTMEAL_PRICING_CRON="0 0 4 * * *"/' \
    -e 's/^SMARTMEAL_PRICING_CLEANUPCRON=.*/SMARTMEAL_PRICING_CLEANUPCRON="0 45 6 * * *"/' .env
compose up -d --no-deps --wait --wait-timeout 240 application
compose exec -T application sh -ec '
    test "$SMARTMEAL_WOLT_SCHEDULING_ENABLED" = true
    test "$SMARTMEAL_PRICING_CRON" = "0 0 4 * * *"
    test "$SMARTMEAL_PRICING_CLEANUPCRON" = "0 45 6 * * *"
'
bash deploy/check.sh 8080
for attempt in {1..30}; do
    if compose exec -T prometheus wget -qO- http://127.0.0.1:9090/api/v1/targets |
        jq -e '[.data.activeTargets[] | select(.health=="up") | .labels.job] | sort == ["node","prometheus","smartmeal"]' >/dev/null &&
        grafana_api prometheus/grafana/api/v1/rules |
        jq -e '[.data.groups[].rules[]] | length == 14 and all(.health == "ok")' >/dev/null; then
        break
    fi
    [[ $attempt -lt 30 ]]
    sleep 4
done
echo "Wolt, METRO, cleanup enabled. Three targets and 14 rules OK."

stage=backup
install -m 644 deploy/smartmeal@.service deploy/smartmeal-*.timer /etc/systemd/system/
systemctl daemon-reload
systemctl enable --now smartmeal-backup.timer
stage=https
compose up -d --no-deps caddy
site=https://smartmeal.io
tls=(--resolve smartmeal.io:443:127.0.0.1)
echo "Waiting for a trusted certificate for smartmeal.io..."
curl -fs "${tls[@]}" --retry 30 --retry-all-errors --retry-delay 4 --max-time 15 \
    "$site/api/v1/recipes?size=1" | jq -e '.totalElements > 0' >/dev/null
[[ $(status --resolve smartmeal.io:80:127.0.0.1 http://smartmeal.io/) = 308 ]]
for path in api/v1/admin/test actuator/health; do
    [[ $(status "${tls[@]}" "$site/$path") = 404 ]]
done
echo "HTTPS OK. Admin API and Actuator return 404."
stage=auto
systemctl enable --now smartmeal-auto.timer
systemctl start smartmeal@auto.service
systemctl is-active smartmeal-auto.timer smartmeal-backup.timer
systemctl list-timers --no-pager 'smartmeal*'
compose --profile public ps
date -Is > data/first-start.complete
echo "SMARTMEAL READY · https://smartmeal.io · $revision"
