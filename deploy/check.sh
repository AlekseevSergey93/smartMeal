#!/usr/bin/env bash
set -euo pipefail
base="http://127.0.0.1:${1:?Expected web port}"
request() {
    curl -fsS --retry 4 --retry-delay 2 --retry-connrefused --max-time 15 "$base/$1"
}
request 'api/v1/recipes?size=1' | jq -e '.content | type == "array"' >/dev/null
request 'catalog' | grep -q 'id="root"'
[[ $(curl -sS --max-time 10 -o /dev/null -w '%{http_code}' "$base/actuator/health") = 404 ]]
