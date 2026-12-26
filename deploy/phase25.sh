#!/usr/bin/env bash
# Run from the deployed VDS tree, after Flyway V31. No writes to the catalog without --apply.
set -Eeuo pipefail
umask 077
cd "$(dirname "$0")/.."
fail() { echo "$*" >&2; exit 1; }
revision=${1:-}
mode=${2:---check}
[[ $# -le 2 && $revision =~ ^[0-9a-f]{40}$ && ( $mode = --check || $mode = --apply ) ]] ||
    fail "Usage: bash deploy/phase25.sh RELEASE_SHA [--check|--apply]"
exec 9>data/operation.lock
flock -n 9 || fail "Deployment or import in progress"
compose() { bash deploy/sm.sh compose "$@"; }
sql() { compose exec -T postgres psql -XqAt -v ON_ERROR_STOP=1 -U smart_meal -d smart_meal "$@"; }
cache() { compose exec -T redis redis-cli --raw "$@"; }
healthy() {
    local service id port
    [[ ! -e data/deploy.pending && $(<data/release) = "$revision" ]] || fail "Check deployed release"
    for service in application web; do
        id=$(compose ps -q "$service")
        [[ $(docker inspect -f '{{index .Config.Labels "org.opencontainers.image.revision"}}|{{.State.Health.Status}}' "$id") = "$revision|healthy" ]] ||
            fail "Wrong or unhealthy $service"
    done
    port=$(compose port web 8080)
    [[ $port = 127.0.0.1:* ]] || fail "Unexpected web binding"
    bash deploy/check.sh "${port##*:}"
}
idle() {
    [[ $(sql -c "SELECT count(*) FROM scrape_run WHERE status='RUNNING'") = 0 ]] || fail "Store sync in progress"
    [[ $(cache PING) = PONG ]] || fail "Redis unavailable"
}
healthy
idle
[[ $(sql -c 'SELECT max(version::int) FROM flyway_schema_history WHERE success') = 31 ]] ||
    fail "Deploy the reviewed V31 release first"
[[ $(df -Pk . | awk 'END {print $4}') -gt 5242880 ]] || fail "Less than 5 GiB free"
before='recipes|57803|307bd5eeb184dddbba2a2b13e7859c46d6019bba8fb63ccdd5b79336873add8f
ingredients|500817|abf22cfd0d4d1b039ee685035c26d721b17d5eb4fd432638829150d99d78d3e1
yields|0|-
allergens|109021|f321da760e8a9fdfb7ad43832ecd19590a4a2675cc8deb32b545a5cd64da063e
tags|136080|13b5cf9bdb1fbd8fb386eaeef7149ae499721dd38f90298727854afa7d3a6a03'
after='recipes|57803|cfb065008370dea6a968ac5e73629d1096f5dcfe944b01dbd26b2bd3e78bae8d
ingredients|500819|a4928f1164e237620ba4efa7b8b60d044c4c853c75b0fad517af06c99863aedb
yields|24|cb2431bb76ac7253bb48c6ea7b327dabb9787d1095f627db71aea828dd908dd7
allergens|109024|cbdfe3b33845035a2e13151cfd83950b150765737903e5692d3a6f86e3801480
tags|136091|7f15b3a980707f49f202e5f3a8dcf29d6d00bdc47d53fd542055d9f033a0139f'
raw=$(sql -c "SELECT count(*), md5(string_agg(md5(ROW(url,payload)::text), '' ORDER BY url COLLATE \"C\")) FROM raw_recipe")
[[ $raw = '57816|cce86863543bc4bbb5fed36a56f540ee' ]] || fail "Source changed. Rehearse on a new copy."
current=$(sql < deploy/phase25-catalog.sql)
if [[ $current = "$before" ]]; then
    originals=$(sql < deploy/phase25-originals.sql)
    small='20000|7447aab283a2212089efbfbac6a593b3
163720|8f686d8c7b49bde87feff3364b9cfa45'
    expanded='21000|423b7428efb9be1dc74119419251bc7b
168488|74ce418d65509bba743f420f8341e014'
    [[ $originals = "$small" || $originals = "$expanded" ]] ||
        fail "Unverified translation sources. Check against a fresh copy before REPARSE."
    echo "V30 catalog verified. REPARSE and DEDUP required."
elif [[ $current = "$after" ]]; then
    echo "V31 catalog verified. Only refresh recipe prices."
else
    echo "$current"
    fail "Unknown catalog state. Rehearse on a new copy before updating."
fi
protected=$(sql < deploy/phase25-preserved.sql)
[[ -n $protected ]] || fail "Missing comparison data"
if [[ $mode = --check ]]; then
    echo "Checks passed. No import requested."
    exit 0
fi
step=backup
trap 'echo "Stopped during $step. Inspect the database and logs before retrying." >&2' ERR
backup=$(bash deploy/sm.sh backup)
file=${backup#Database backup: }
[[ $file = data/backups/smartmeal-*.dump && -s $file ]] || fail "Backup missing"
echo "$backup"
compose exec -T postgres pg_restore --no-acl --no-owner --file=/dev/null < "$file"
sha256sum "$file"
work=$(mktemp -d data/backups/phase25.XXXXXXXX)
echo "Run logs: $work"
printf '%s\n' "$protected" > "$work/preserved"
importer() {
    compose run --rm --no-deps -T --pull never importer --server.address=127.0.0.1 "$@"
}
if [[ $current = "$before" ]]; then
    step=import
    idle
    importer --smartmeal.catalog.import.stages=REPARSE,DEDUP > "$work/import.log" 2>&1
    grep -q 'processed=57803, imported=57803, failed=0' "$work/import.log"
    grep -q 'Deduplication finished: .*duplicatesLinked=0,' "$work/import.log"
fi
step=verification
sql < deploy/phase25-catalog.sql > "$work/catalog"
diff -u <(echo "$after") "$work/catalog"
sql < deploy/phase25-preserved.sql > "$work/preserved.after"
diff -u "$work/preserved" "$work/preserved.after"
step=prices
idle
importer --refresh-recipe-prices --spring.data.redis.timeout=90s --spring.data.redis.connect-timeout=30s > "$work/prices.log" 2>&1
costed=$(sed -n 's/.*Recipe prices refreshed: .*recipesCosted=\([0-9]*\)\].*/\1/p' "$work/prices.log")
key=smartmeal:pricing:recipe-portion-cost
[[ $costed =~ ^[1-9][0-9]*$ && $(cache HLEN "$key") = "$((costed + 1))" && $(cache HEXISTS "$key" calculated-at) = 1 ]] ||
    fail "Check price refresh and Redis"
sql -c "SELECT status, count(*), count(*) FILTER (WHERE meal_category IN ('MAIN','DESSERT','SNACK','SALAD','SOUP','BREAKFAST'))
        FROM recipe WHERE duplicate_of IS NULL GROUP BY status ORDER BY status"
healthy
echo "V31 verified, $costed recipes with a full price"
