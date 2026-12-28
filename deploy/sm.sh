#!/usr/bin/env bash
# Server-side operations. Keep Compose and this script under root control.
set -euo pipefail
cd "$(dirname "$0")/.."
umask 077
[[ -s .env && -d data/backups ]] || { echo "Run deploy/init.sh first" >&2; exit 1; }
current=unreleased
if [[ -f data/release ]]; then
    current=$(<data/release)
    [[ $current =~ ^[0-9a-f]{40}$ ]]
fi
export SMARTMEAL_RELEASE=$current

compose() {
    docker compose -f compose.vps.yml "$@"
}

backup() {
    local file
    file="data/backups/smartmeal-$(date -u +%Y%m%dT%H%M%SZ)-$$.dump"
    compose exec -T postgres pg_dump -U smart_meal -d smart_meal -Fc --no-acl > "$file.part"
    compose exec -T postgres pg_restore --list < "$file.part" >/dev/null
    mv "$file.part" "$file"
    echo "Database backup: $file"
}

revision() {
    docker image inspect --format '{{ index .Config.Labels "org.opencontainers.image.revision" }}' "$1"
}

deploy() {
    local requested=$1 registry sha image port
    registry=$(compose config --format json | jq -er '.services.application.image | split("-app:")[0]')
    if [[ $requested = main ]]; then
        docker pull --quiet "$registry-app:main"
        sha=$(revision "$registry-app:main")
    else
        sha=$requested
    fi
    [[ $sha =~ ^[0-9a-f]{40}$ ]] || { echo "Invalid revision" >&2; exit 1; }
    if [[ $sha = "$current" && $requested = main && ! -e data/deploy.pending ]]; then
        echo "Already deployed $current"
        return
    fi
    for image in "$registry-app:$sha" "$registry-web:$sha"; do
        docker image inspect "$image" >/dev/null 2>&1 || docker pull --quiet "$image"
        [[ $(revision "$image") = "$sha" ]] || { echo "Revision mismatch: $image" >&2; exit 1; }
    done
    backup
    # If Flyway or health checks fail, further automatic changes require operator review.
    echo "$sha" > data/deploy.pending
    export SMARTMEAL_RELEASE=$sha
    compose up -d --no-deps --pull never --wait --wait-timeout 240 application web
    port=$(compose port web 8080)
    bash deploy/check.sh "${port##*:}"
    mv data/deploy.pending data/release
    echo "Deployed $sha (previous: $current)"
}

command=${1:-help}
shift || true
case "$command" in
    compose) compose "$@"; exit ;;
    backup)
        exec 8>data/backup.lock
        flock -w 600 8
        backup
        exit ;;
    auto)
        hour=$(TZ=Asia/Nicosia date +%H)
        if (( 10#$hour < 7 || 10#$hour >= 23 )); then exit 0; fi
        if [[ $current = unreleased || -e data/deploy.pending ]]; then
            echo "Manual deployment required" >&2
            exit 1
        fi ;;
    import|deploy|publish|rollback-publication) ;;
    *) echo "Usage: $0 compose ... | backup | import STAGES | publish [LIMIT] | rollback-publication | deploy [SHA] | auto" >&2; exit 2 ;;
esac

# Hold the lock throughout a long import, including while SSH is disconnected.
exec 9>data/operation.lock
if ! flock -n 9; then
    echo "Another deployment or import is running"
    if [[ $command = auto ]]; then exit 0; fi
    exit 1
fi
if [[ $command = publish ]]; then
    [[ $current != unreleased && ! -e data/deploy.pending ]]
    limit=30000
    if [[ -s data/publication.limit ]]; then limit=$(<data/publication.limit); fi
    limit=${1:-$limit}
    [[ $limit =~ ^(0|[1-9][0-9]*)$ ]]
    install -d -m 755 -o 10001 -g 10001 data/publication
    export SMARTMEAL_PUBLICATION_INPUT
    SMARTMEAL_PUBLICATION_INPUT=$(mktemp -d "$PWD/data/publication-input.XXXXXXXX")
    trap 'rm -rf -- "$SMARTMEAL_PUBLICATION_INPUT"' EXIT
    # Apply the total only after preserving the current recipe URLs.
    scope=paired
    if [[ $limit == 0 ]]; then scope=0; fi
    compose run --rm --no-deps importer "--export-publication=$scope"
    exclude=()
    if [[ -f data/publication.exclude ]]; then exclude=(--exclude data/publication.exclude); fi
    python3 deploy/select_publication.py data/reports/publication.jsonl "$SMARTMEAL_PUBLICATION_INPUT/selected.jsonl" \
        data/publication/current "$limit" "${exclude[@]}"
    compose cp web:/opt/generate.cjs "$SMARTMEAL_PUBLICATION_INPUT/generate.cjs"
    mkdir -p "$SMARTMEAL_PUBLICATION_INPUT/web"
    compose cp web:/srv/web/. "$SMARTMEAL_PUBLICATION_INPUT/web/"
    chown -R 10001:10001 "$SMARTMEAL_PUBLICATION_INPUT"
    chmod -R u+rX "$SMARTMEAL_PUBLICATION_INPUT"
    result=$(compose run --rm -T --no-deps -e SMARTMEAL_EXPECT_PAIRS="$limit" -e SMARTMEAL_STAGE_ONLY=1 publication)
    echo "$result"
    candidate=$(jq -er '.version' <<<"$result")
    [[ $candidate =~ ^release-[0-9a-f-]{36}$ ]]
    origin=$(compose --profile jobs config --format json | jq -er '.services.publication.entrypoint[-2]')
    python3 deploy/verify_publication.py "data/publication/$candidate" "$origin" "$limit" --activate
    echo "$limit" > data/publication.limit.part
    mv -f data/publication.limit.part data/publication.limit
elif [[ $command = rollback-publication ]]; then
    cd data/publication
    old=$(readlink previous)
    [[ $old =~ ^release-[0-9a-f-]+$ ]]
    [[ -s $old/sitemap.xml || ( -s $old/privacy-only && -s $old/en/privacy.html && -s $old/ru/privacy.html ) ]]
    ln -s "$old" "rollback-$$"
    mv -Tf "rollback-$$" current
elif [[ $command = import ]]; then
    [[ $current != unreleased && ! -e data/deploy.pending ]]
    [[ ${1:-} =~ ^[A-Z_]+(,[A-Z_]+)*$ ]]
    compose run --rm --no-deps importer "--smartmeal.catalog.import.stages=$1"
else
    exec 8>data/backup.lock
    flock -w 600 8
    deploy "${1:-main}"
fi
