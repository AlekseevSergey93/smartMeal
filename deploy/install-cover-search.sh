#!/usr/bin/env bash
# Invoked in a TTY. Compile only the additional command, never replace the running app or web image.
set -euo pipefail
export PATH=/usr/sbin:/usr/bin:/sbin:/bin LC_ALL=C
umask 077
cd /opt/smartmeal
[[ $EUID = 0 && -s data/release && ! -e data/deploy.pending && $1 =~ ^[0-9a-f]{40}$ ]]
[[ $(printf '%s' "$3" | sha256sum | cut -d' ' -f1) = "$2" ]]
exec 7>data/cover-search.lock
flock -w 1200 7 || { echo "Cover search busy" >&2; exit 1; }
app() { bash deploy/sm.sh compose "$@"; }
sql() { app exec -T postgres psql -XqAt -v ON_ERROR_STOP=1 -U smart_meal -d smart_meal "$@"; }
app_id=$(app ps -q application)
[[ $(docker inspect -f '{{index .Config.Labels "io.smartmeal.cover-queue"}}' "$app_id") = 1 ]]
[[ $(sql -c "SELECT to_regclass('monitoring.image_progress') IS NOT NULL") = t ]]
[[ $(df -Pk data/images | awk 'END {print $4}') -gt 12582912 ]] || { echo "Need 12 GiB free" >&2; exit 1; }
echo "COVER_SEARCH_SETUP $1"
sql -c "SELECT count(*) AS visible_without_source FROM recipe
    WHERE status<>'HIDDEN' AND duplicate_of IS NULL AND image_path IS NULL AND source_image_url IS NULL" -x
df -h data/images
export COVER_REVISION="$1" COVER_BASE
COVER_BASE=$(docker inspect -f '{{.Config.Image}}' "$app_id")
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
printf '%s' "$3" | base64 -d | tar --no-same-owner -xzf - -C "$work"
install -d -m 755 "$work/deploy/cover-search/src"
install -m 644 "$work"/application/src/main/java/org/smart/meal/catalog/importer/Cover*.java \
    "$work/deploy/cover-search/src/"
install -d -m 755 -o 10001 -g 10001 data/images/commons
install -d -m 700 -o 10001 -g 10001 data/cover-model
# Build from a staging directory. A failed build leaves an existing service on its old image.
docker build --build-arg "APP=$COVER_BASE" -t "local/smartmeal-cover-search:$COVER_REVISION" \
    "$work/deploy/cover-search"
covers() { docker compose -f compose.cover-search.yml "$@"; }
install -m 644 "$work/compose.cover-search.yml" compose.cover-search.yml
echo 'Installing local vision model...'
# A TTY is needed for sudo only. A background process group reading it can be suspended by SIGTTIN.
log=data/cover-model-install.log
timeout -k 30s 60m docker compose -f compose.cover-search.yml run -T --interactive=false --rm --no-deps cover-pull \
    </dev/null > "$log" 2>&1 &
pull_pid=$!
for ((elapsed=0; ; elapsed+=2)); do
    kill -0 "$pull_pid" 2>/dev/null || break
    if (( elapsed % 30 == 0 )); then
        printf 'COVER_SEARCH_MODEL elapsed_s=%s model_kib=%s log_bytes=%s\n' \
            "$elapsed" "$(du -sk data/cover-model | cut -f1)" "$(stat -c %s "$log" 2>/dev/null || echo 0)"
    fi
    sleep 2
done
if wait "$pull_pid"; then
    echo COVER_SEARCH_MODEL_READY
else
    echo "COVER_SEARCH_MODEL_ERROR exit=$?"
    tail -c 1500 "$log" >&2
    exit 1
fi
covers up -d --wait --wait-timeout 180 cover-vision
# No database changes before the model and build have succeeded. App deployments use the same lock.
exec 9>data/operation.lock
echo 'Waiting for the current import or deployment to finish...'
flock -w 2400 9
[[ ! -e data/deploy.pending && $(app ps -q application) = "$app_id" ]]
bash deploy/sm.sh backup
if [[ ! -s .secrets/cover_db ]]; then
    openssl rand -hex 32 > .secrets/cover_db
fi
chown 10001:10001 .secrets/cover_db
chmod 400 .secrets/cover_db
[[ $(<.secrets/cover_db) =~ ^[0-9a-f]{64}$ ]]
sql -1 -f - < "$work/application/src/main/resources/db/migration/V27__recipe_cover_search.sql"
{ printf '\\set cover_pw %s\n' "$(<.secrets/cover_db)"; cat "$work/deploy/cover-search/setup.sql"; } |
    app exec -T postgres psql -XqAt -v ON_ERROR_STOP=1 -U postgres -d smart_meal
sql -c "INSERT INTO catalog_cover_search(recipe_id) SELECT id FROM catalog_cover_input ON CONFLICT DO NOTHING"
sql -1 -f - < "$work/deploy/cover-search/reviewed.sql"
install -d -m 755 deploy/cover-search/src
install -m 644 "$work"/deploy/cover-search/src/*.java deploy/cover-search/src/
install -m 644 "$work"/deploy/cover-search/{Dockerfile,setup.sql,reviewed.sql} deploy/cover-search/
printf '%s\n' "$COVER_REVISION" > deploy/cover-search/revision
printf '%s\n' "$COVER_BASE" > deploy/cover-search/base
install -m 644 "$work"/deploy/cover-search.sh "$work"/deploy/smartmeal-cover-search.{timer,service} deploy/
install -m 644 deploy/smartmeal-cover-search.{timer,service} /etc/systemd/system/
install -m 644 "$work/monitoring/grant.sh" monitoring/grant.sh
install -m 644 "$work/monitoring/grafana/dashboards/cover-search.json" monitoring/grafana/dashboards/
flock -u 9
systemctl daemon-reload
flock -u 7
systemctl enable --now smartmeal-cover-search.timer
systemctl is-active smartmeal-cover-search.timer
bash deploy/cover-search.sh status
echo 'COVER_SEARCH_ENABLED'
grafana="http://$(app port grafana 3000)"
for attempt in {1..18}; do
    if printf 'user = "admin:%s"\n' "$(<.secrets/grafana_password)" |
        curl --config - --max-time 8 -fs "$grafana/api/dashboards/uid/sm-cover-search" |
        jq -e '.dashboard.uid == "sm-cover-search"' >/dev/null; then
        echo 'COVER_SEARCH_DASHBOARD_OK'
        break
    fi
    sleep 3
done
for attempt in {1..40}; do
    if [[ $(sql -c "SELECT EXISTS(SELECT FROM catalog_cover_search WHERE state='COMPLETED')
             OR NOT EXISTS (SELECT FROM catalog_cover_search WHERE state IN ('PENDING','APPROVED','PROCESSING','RETRY'))") = t ]]; then
        bash deploy/cover-search.sh status
        echo 'COVER_SEARCH_STARTED'
        exit 0
    fi
    sleep 3
done
if [[ $(sql -c "SELECT EXISTS(SELECT FROM catalog_cover_search WHERE state='PROCESSING')") = t ]]; then
    bash deploy/cover-search.sh status
    echo 'COVER_SEARCH_STARTED'
    exit 0
fi
echo 'Check journalctl -u smartmeal-cover-search.service' >&2
exit 1
