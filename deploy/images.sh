#!/usr/bin/env bash
# The timer runs one batch. Never keep the deployment lock through a source cooldown.
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
compose() { bash deploy/sm.sh compose "$@"; }
sql() { compose exec -T postgres psql -XqAt -v ON_ERROR_STOP=1 -U smart_meal -d smart_meal "$@"; }
status() { sql -c "SELECT * FROM monitoring.image_progress WHERE source='EDA_RU'" -x; }
case "${1:-}" in
    status) status; exit ;;
    pause)
        systemctl disable --now smartmeal-images.timer
        sql -c "UPDATE catalog_image_run SET state='PAUSED', updated_at=now()
                WHERE source='EDA_RU' AND state IN ('WAITING','RUNNING')"
        exit ;;
    resume|retry)
        exec 9>data/operation.lock
        flock -n 9 || { echo "Wait for the current batch or deployment" >&2; exit 1; }
        [[ ! -e data/deploy.pending ]]
        if [[ $1 = retry ]]; then
            sql -c "UPDATE catalog_image_job SET attempts=0, status='PENDING', updated_at=now()
                    WHERE source='EDA_RU' AND status='FAILED'"
        fi
        sql -c "UPDATE catalog_image_run SET state='WAITING', updated_at=now() WHERE source='EDA_RU'"
        systemctl enable --now smartmeal-images.timer
        exit ;;
    run) ;;
    *) echo "Usage: bash deploy/images.sh run|status|pause|resume|retry" >&2; exit 2 ;;
esac

exec 9>data/operation.lock
flock -n 9 || exit 0
[[ -s data/release && ! -e data/deploy.pending ]] || exit 0
# Also wait for the application after a host restart. Never start an old importer without the migration.
[[ $(compose ps --status running -q web) && $(compose ps --status running -q application) ]] || exit 0
[[ $(docker inspect -f '{{index .Config.Labels "io.smartmeal.cover-queue"}}' "$(compose ps -q application)") = 1 ]] || exit 0
port=$(compose port web 8080)
curl -fsS --max-time 10 "http://$port/api/v1/recipes?size=1" >/dev/null || exit 0
plan=$(sql -c "SELECT r.phase, count(*) FILTER (WHERE NOT j.local_file AND j.checked_media)
    FROM catalog_image_run r LEFT JOIN catalog_image_job j USING (source)
    WHERE r.source='EDA_RU' AND r.state IN ('WAITING','RUNNING')
      AND NOT EXISTS (SELECT FROM catalog_source_pause WHERE source=r.source AND retry_at>now())
    GROUP BY r.phase
    HAVING count(*) FILTER (WHERE j.status IN ('PENDING','PROCESSING')) > 0
        OR coalesce(min(j.retry_at), now()) <= now()")
[[ -n $plan ]] || exit 0
IFS='|' read -r phase pilot <<< "$plan"
limit=500
if [[ $phase = PILOT ]]; then limit=$((100 - pilot)); fi
sql -c "UPDATE catalog_image_run SET state='RUNNING', updated_at=now()
        WHERE source='EDA_RU' AND state <> 'PAUSED'"
# A failed container or verification requires review. A killed host leaves RUNNING resumable.
on_error() {
    sql -c "UPDATE catalog_image_run SET state='FAILED', updated_at=now()
            WHERE source='EDA_RU' AND state='RUNNING'" || true
}
trap on_error ERR
if (( limit > 0 )); then
    echo "EDA_RU $phase · limit $limit"
    if compose run -T --rm --no-deps importer --smartmeal.catalog.import.stages=IMAGES \
        --smartmeal.catalog.import.sources=EDA_RU --smartmeal.catalog.import.images.batch="$phase" \
        --smartmeal.catalog.import.max-images="$limit"; then
        echo "Batch processed"
    else
        state=$(sql -c "SELECT state FROM catalog_image_run WHERE source='EDA_RU'")
        if [[ $state = WAITING ]]; then echo "Source cooldown"; exit 0; fi
        on_error
        echo "Batch stopped. Check the importer log and the dashboard." >&2
        exit 1
    fi
fi

sql -c "COPY (SELECT r.code, j.url, j.status, j.attempts, j.last_error, j.retry_at
    FROM catalog_image_job j JOIN recipe r ON r.id=j.recipe_id
    WHERE j.source='EDA_RU' AND j.status IN ('FAILED','RETRY') ORDER BY j.url) TO STDOUT WITH CSV HEADER" \
    > data/images-errors.csv.part
mv data/images-errors.csv.part data/reports/images-errors.csv
if [[ $(sql -c "SELECT NOT EXISTS (SELECT FROM catalog_image_job WHERE source='EDA_RU'
        AND status IN ('PENDING','PROCESSING','RETRY'))") = t ]]; then
    # Reconcile the final paths with the actual volume, including files from earlier batches.
    sql -c "SELECT image_path FROM catalog_image_job WHERE source='EDA_RU' AND status='COMPLETED'" > data/images.paths
    while IFS= read -r path; do
        if [[ $path != recipes/*/*.webp || ! -s data/images/$path ]]; then
            echo "Missing WebP: $path" >&2
            on_error
            exit 1
        fi
    done < data/images.paths
fi
bytes=$(du -sk data/images | cut -f1)
# Verify the entire local cohort, then 100 successful downloads (also across restarts).
# A few missing URLs are reported individually. Stop a broadly failing pilot before bulk downloads.
state=$(sql -c "WITH totals AS (
    SELECT count(*) FILTER (WHERE local_file AND NOT checked_media) AS unverified,
           count(*) FILTER (WHERE local_file AND status='FAILED') AS bad_local,
           count(*) FILTER (WHERE NOT local_file AND checked_media) AS pilot,
           count(*) FILTER (WHERE status IN ('FAILED','RETRY')) AS errors,
           count(*) FILTER (WHERE status IN ('RETRY','PENDING','PROCESSING')) AS remaining
    FROM catalog_image_job WHERE source='EDA_RU')
    UPDATE catalog_image_run SET updated_at=now(), disk_bytes=$bytes::bigint*1024,
      state=CASE WHEN bad_local>0 OR (phase='PILOT' AND errors>5) THEN 'FAILED'
                 WHEN state='PAUSED' THEN 'PAUSED'
                 WHEN remaining=0 AND NOT EXISTS (
                     SELECT FROM recipe r LEFT JOIN catalog_image_job j ON r.id=j.recipe_id
                     WHERE r.source='EDA_RU' AND (j.recipe_id IS NULL OR r.image_path IS DISTINCT FROM j.image_path
                         OR r.source_image_url IS DISTINCT FROM j.url)) THEN 'DONE' ELSE 'WAITING' END,
      phase=CASE WHEN phase='LOCAL' AND unverified=0 THEN 'PILOT'
                 WHEN phase='PILOT' AND pilot>=100 AND errors<=5 THEN 'BULK' ELSE phase END
    FROM totals WHERE source='EDA_RU' RETURNING state")
sql -c "COPY (SELECT * FROM monitoring.image_progress WHERE source='EDA_RU') TO STDOUT WITH CSV HEADER" \
    > data/images-summary.csv.part
mv data/images-summary.csv.part data/reports/images-summary.csv
status
flock -u 9
if [[ $state = FAILED ]]; then exit 1; fi
if [[ $state = DONE ]]; then systemctl disable --now smartmeal-images.timer; fi
# Give a pending auto-deployment an opportunity even when the regular checks hit a busy lock.
if systemctl is-active --quiet smartmeal-auto.timer; then systemctl start --no-block smartmeal@auto.service; fi
