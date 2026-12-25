#!/usr/bin/env bash
# The alternative cover queue owns neither the source URLs nor recipe.image_path.
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
app() { bash deploy/sm.sh compose "$@"; }
sql() { app exec -T postgres psql -XqAt -v ON_ERROR_STOP=1 -U smart_meal -d smart_meal "$@"; }
covers() {
    export COVER_REVISION COVER_BASE
    COVER_REVISION=$(<deploy/cover-search/revision)
    COVER_BASE=$(<deploy/cover-search/base)
    docker compose -f compose.cover-search.yml "$@"
}
status() {
    sql -c "SELECT state, count(*), max(updated_at) FROM catalog_cover_search GROUP BY state ORDER BY 1;
            SELECT * FROM monitoring.cover_limits"
}
report() {
    sql -c "COPY (SELECT * FROM monitoring.cover_search ORDER BY updated_at DESC) TO STDOUT WITH CSV HEADER" \
        > data/reports/cover-search.csv.part
    mv data/reports/cover-search.csv.part data/reports/cover-search.csv
    bytes=$(du -sk data/images/commons | cut -f1)
    sql -c "COPY (SELECT coalesce(provider,'-') AS provider, state, count(*) AS recipes,
        sum(webp_bytes) AS webp_bytes, $bytes::bigint*1024 AS total_disk_bytes
        FROM monitoring.cover_search GROUP BY 1,2 ORDER BY 1,2) TO STDOUT WITH CSV HEADER" \
        > data/reports/cover-search-summary.csv.part
    mv data/reports/cover-search-summary.csv.part data/reports/cover-search-summary.csv
}
case ${1:-status} in
    status) status; exit ;;
    pause) systemctl disable --now smartmeal-cover-search.timer; exit ;;
    resume) systemctl enable --now smartmeal-cover-search.timer; exit ;;
    approve|reject|retry)
        [[ ${2:-} =~ ^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$ ]] || { echo "Expected recipe UUID" >&2; exit 1; }
        case $1 in
            approve) change="state='APPROVED',reviewed=true,attempts=0 WHERE state='REVIEW'" ;;
            reject) change="state='NO_MATCH',reason='Rejected by reviewer',reviewed=true WHERE state='REVIEW'" ;;
            retry) change="state='PENDING',candidate=NULL,reviewed=false,attempts=0,retry_at=NULL
                          WHERE state IN ('NO_MATCH','FAILED','SKIPPED')" ;;
        esac
        state=$(sql -c "UPDATE catalog_cover_search SET updated_at=now(), $change AND recipe_id='$2' RETURNING state")
        [[ -n $state ]] || { echo "No eligible record" >&2; exit 1; }
        echo "$2 $state"
        exit ;;
    run) ;;
    *) echo "Usage: bash deploy/cover-search.sh status|pause|resume|approve ID|reject ID|retry ID|run" >&2; exit 2 ;;
esac
exec 8>data/cover-search.lock
flock -n 8 || exit 0
[[ -s data/release && ! -e data/deploy.pending ]] || exit 0
[[ $(sql -c "SELECT EXISTS(SELECT FROM monitoring.cover_limits WHERE provider IN ('worker','wikimedia'))") = f ]] || exit 0
# Pick up new recipes even after the initial queue has drained. Avoid starting Java on every empty tick.
sql -c "INSERT INTO catalog_cover_search(recipe_id)
        SELECT id FROM catalog_cover_input ON CONFLICT DO NOTHING"
if [[ $(sql -c "SELECT EXISTS(SELECT FROM catalog_cover_search
        WHERE state IN ('PENDING','PROCESSING','APPROVED') OR (state='RETRY' AND retry_at<=now()))") = t ]]; then
    [[ $(df -Pk data/images/commons | awk 'END {print $4}') -gt 5242880 ]] || { echo "Less than 5 GiB free" >&2; exit 1; }
    covers up -d --wait --wait-timeout 120 cover-vision
    covers run -T --rm --no-deps cover-search
    report
    status
fi
